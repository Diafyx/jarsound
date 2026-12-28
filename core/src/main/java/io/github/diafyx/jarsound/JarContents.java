package io.github.diafyx.jarsound;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.module.InvalidModuleDescriptorException;
import java.lang.module.ModuleDescriptor;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** The facts about one JAR that the checks need. It only reads the file. It never runs or unpacks what is inside. */
final class JarContents {
    static final String MANIFEST = "META-INF/MANIFEST.MF";
    private static final int HEADER_BYTES = 64 * 1024;
    private static final int MAX_NATIVE_BYTES = 300_000_000;
    /** For the manifest and other small files. A tiny JAR could unpack to a huge one and use up all memory. */
    private static final int MAX_SMALL_BYTES = 20_000_000;
    private static final Pattern VERSIONED = Pattern.compile("META-INF/versions/(9|[1-9][0-9]{1,3})/(.+)");
    private static final Pattern FILE_VERSION = Pattern.compile("-(\\d+(?:\\.\\d+)*[^/\\\\]*)\\.jar$");

    final Map<String, NativeFile> natives = new LinkedHashMap<>();
    final Map<String, Glibc> glibc = new LinkedHashMap<>();
    boolean multiRelease;
    int versionedFiles;
    /** Classes that exist only in META-INF/versions, with no copy in the normal part of the JAR. */
    final List<String> onlyVersioned = new ArrayList<>();
    /** The highest Java version of the normal classes, or 0. */
    int javaVersion;
    String newestClass;
    /** True if there is a module-info.class that Java uses. */
    boolean moduleFile;
    /** The module name the author chose, or null. "?" if there is a module file that this Java cannot read. */
    String moduleName;
    /** The release number, or null if it is not clear. */
    String version;

    static JarContents read(Path jar) throws IOException {
        JarContents c = new JarContents();
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            Map<Integer, ZipEntry> moduleFiles = new TreeMap<>();
            List<ZipEntry> poms = new ArrayList<>();
            Attributes manifest = new Attributes();
            for (ZipEntry entry : Collections.list(zip.entries())) {
                String name = entry.getName();
                Matcher versioned = VERSIONED.matcher(name);
                if (entry.isDirectory()) {
                    continue;
                }
                if (versioned.matches()) {
                    c.versionedFiles++;
                    if (versioned.group(2).equals("module-info.class")) {
                        moduleFiles.put(Integer.parseInt(versioned.group(1)), entry);
                    } else if (name.endsWith(".class") && zip.getEntry(versioned.group(2)) == null) {
                        c.onlyVersioned.add(name);
                    }
                }
                if (name.equals("module-info.class")) {
                    moduleFiles.put(0, entry);
                } else if (name.equalsIgnoreCase(MANIFEST)) {
                    manifest = new Manifest(small(zip, entry)).getMainAttributes();
                } else if (name.endsWith(".class")) {
                    if (!name.startsWith("META-INF/")) {
                        c.readClass(zip, entry);
                    }
                } else {
                    if (name.startsWith("META-INF/maven/") && name.endsWith("/pom.properties")) {
                        poms.add(entry);
                    }
                    c.readNative(zip, entry);
                }
            }
            String on = manifest.getValue(Attributes.Name.MULTI_RELEASE);
            c.multiRelease = on != null && on.strip().equalsIgnoreCase("true");
            c.readModule(zip, moduleFiles, manifest);
            c.readVersion(zip, poms, manifest, jar);
        }
        return c;
    }

    private static InputStream small(ZipFile zip, ZipEntry entry) throws IOException {
        try (InputStream in = zip.getInputStream(entry)) {
            byte[] data = in.readNBytes(MAX_SMALL_BYTES + 1);
            if (data.length > MAX_SMALL_BYTES) {
                throw new IOException(entry.getName() + " is too big");
            }
            return new ByteArrayInputStream(data);
        }
    }

    private void readClass(ZipFile zip, ZipEntry entry) throws IOException {
        try (InputStream in = zip.getInputStream(entry)) {
            byte[] start = in.readNBytes(8);
            if (start.length == 8 && (start[0] & 0xff) == 0xca && (start[1] & 0xff) == 0xfe) {
                int java = ((start[6] & 0xff) << 8 | start[7] & 0xff) - 44;
                if (java > javaVersion) {
                    javaVersion = java;
                    newestClass = entry.getName();
                }
            }
        }
    }

    private void readNative(ZipFile zip, ZipEntry entry) throws IOException {
        try (InputStream in = zip.getInputStream(entry)) {
            byte[] start = in.readNBytes(HEADER_BYTES);
            NativeFile file = NativeFile.read(start);
            if (file == null) {
                return;
            }
            natives.put(entry.getName(), file);
            if (file.format() == NativeFile.Format.ELF && entry.getSize() <= MAX_NATIVE_BYTES) {
                byte[] rest = in.readNBytes(MAX_NATIVE_BYTES);
                byte[] all = java.util.Arrays.copyOf(start, start.length + rest.length);
                System.arraycopy(rest, 0, all, start.length, rest.length);
                Glibc needed = Glibc.read(all);
                if (needed != null) {
                    glibc.put(entry.getName(), needed);
                }
            }
        }
    }

    private void readModule(ZipFile zip, Map<Integer, ZipEntry> files, Attributes manifest) throws IOException {
        for (Map.Entry<Integer, ZipEntry> e : files.entrySet()) {
            if (e.getKey() != 0 && !multiRelease) {
                continue; // Java ignores it
            }
            moduleFile = true;
            try {
                moduleName = ModuleDescriptor.read(small(zip, e.getValue())).name();
            } catch (InvalidModuleDescriptorException x) {
                moduleName = "?";
            }
            return;
        }
        String name = manifest.getValue("Automatic-Module-Name");
        moduleName = name == null || name.isBlank() ? null : name.strip();
    }

    private void readVersion(ZipFile zip, List<ZipEntry> poms, Attributes manifest, Path jar) throws IOException {
        if (poms.size() == 1) {
            Properties p = new Properties();
            try {
                p.load(small(zip, poms.get(0)));
            } catch (IllegalArgumentException e) {
                p.clear();
            }
            version = p.getProperty("version");
        }
        Matcher m = FILE_VERSION.matcher(jar.toString());
        if (version == null && m.find()) {
            version = m.group(1);
        }
        if (version == null) {
            version = manifest.getValue(Attributes.Name.IMPLEMENTATION_VERSION);
        }
    }
}
