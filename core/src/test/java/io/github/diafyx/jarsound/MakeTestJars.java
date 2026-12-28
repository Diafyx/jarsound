package io.github.diafyx.jarsound;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.tools.ToolProvider;

/**
 * Makes small test JARs: good and bad ones for each check.
 * It also writes index.csv with the answer the tool must give for each JAR.
 * The native files hold only headers. They are enough to read, but they cannot run.
 */
public class MakeTestJars {
    static final int ELF_X86 = 3, ELF_ARM = 40, ELF_X64 = 62, ELF_ARM64 = 183;
    static final int PE_X86 = 0x14c, PE_X64 = 0x8664, PE_ARM64 = 0xaa64;
    static final int MAC_X64 = 0x01000007, MAC_ARM64 = 0x0100000c;

    static Path out;
    static Path work;
    static final List<String> index = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        out = Path.of(args[0]);
        Files.createDirectories(out);
        work = Files.createTempDirectory(out, "work");
        index.add("check,kind,jar,previous,expected");
        try {
            cpuFolder();
            fileEnding();
            multiRelease();
            javaLevel();
            moduleLost();
            platformLost();
            glibc();
        } finally {
            deleteTree(work);
        }
        Files.write(out.resolve("index.csv"), index);
        System.out.println("Made " + (index.size() - 1) + " cases in " + out);
    }

    // Check 1: the CPU in the file must match the folder name.
    static void cpuFolder() throws Exception {
        Jar good = new Jar("1.0.0").demoClass(8)
            .add("native/linux-x86/libdemo.so", elf(ELF_X86, "2.17"))
            .add("native/linux-x86-64/libdemo.so", elf(ELF_X64, "2.17"))
            .add("native/linux-aarch64/libdemo.so", elf(ELF_ARM64, "2.17"))
            .add("native/win32-x86-64/demo.dll", pe(PE_X64))
            .add("native/darwin-aarch64/libdemo.dylib", macho(MAC_ARM64));
        good.save("1-cpu-folder/good-common-names", "", "none");
        // Folder names that are easy to read wrong.
        new Jar("1.0.0").demoClass(8)
            .add("Linux/armv8_32/libdemo.so", elf(ELF_ARM, "2.17"))
            .add("native/linux/ARM_64/libdemo.so", elf(ELF_ARM64, "2.17"))
            .add("native/win32/x64/demo.dll", pe(PE_X64))
            .add("native/darwin/libdemo.dylib", machoUniversal())
            .save("1-cpu-folder/good-tricky-names", "", "none");
        // A .NET library says x86 in its header but runs on every CPU.
        new Jar("1.0.0").demoClass(8)
            .add("runtimes/win-x64/demo.dll", dotnet())
            .save("1-cpu-folder/good-dotnet-library", "", "none");
        new Jar("1.0.0").demoClass(8)
            .add("linux-x86/libdemo.so", elf(ELF_X64, "2.17"))
            .add("linux-x86-64/libdemo.so", elf(ELF_X64, "2.17"))
            .save("1-cpu-folder/bad-64bit-in-32bit-folder", "", "error native-platform linux-x86/libdemo.so");
        new Jar("1.0.0").demoClass(8)
            .add("native/linux-x86-64/libdemo.so", pe(PE_X64))
            .save("1-cpu-folder/bad-windows-file-in-linux-folder", "", "error native-platform native/linux-x86-64/libdemo.so");
    }

    // Check 2: the file ending must fit the system the file is for.
    static void fileEnding() throws Exception {
        new Jar("1.0.0").demoClass(8)
            .add("native/Windows/arm64/demo.dll", pe(PE_ARM64))
            .add("native/Mac/x86_64/libdemo.jnilib", macho(MAC_X64))
            .save("2-file-ending/good", "", "none");
        new Jar("1.0.0").demoClass(8)
            .add("native/Windows/x86_64/demo.dll", pe(PE_X64))
            .add("native/Windows/arm64/libdemo.so", pe(PE_ARM64))
            .save("2-file-ending/bad-windows-file-named-so", "", "error native-ending native/Windows/arm64/libdemo.so");
        // lz4 1.3 does this on purpose: its own code asks for this name.
        new Jar("1.0.0").demoClass(8)
            .add("win32/amd64/libdemo.so", pe(PE_X64))
            .save("2-file-ending/ask-only-windows-file-named-so", "", "question native-ending win32/amd64/libdemo.so");
    }

    // Check 3: the Multi-Release setting and the versioned classes must go together.
    static void multiRelease() throws Exception {
        new Jar("1.0.0").demoClass(8).multiRelease().versionedClass(17)
            .save("3-multi-release/good-both", "", "none");
        new Jar("1.0.0").demoClass(8)
            .save("3-multi-release/good-neither", "", "none");
        new Jar("1.0.0").demoClass(8).multiRelease()
            .save("3-multi-release/bad-setting-without-classes", "", "error multi-release META-INF/MANIFEST.MF");
        new Jar("1.0.0").demoClass(11).multiRelease()
            .save("3-multi-release/ask-setting-without-classes-java-11", "", "question multi-release META-INF/MANIFEST.MF");
        new Jar("1.0.0").demoClass(8)
            .add("META-INF/versions/11/demo/Extra.class", compile(11, "demo/Demo.class"))
            .save("3-multi-release/bad-classes-without-setting", "", "error multi-release META-INF/MANIFEST.MF");
        // The normal copy of the class is there, so nothing breaks.
        new Jar("1.0.0").demoClass(8).versionedClass(11)
            .save("3-multi-release/ask-ignored-but-normal-copy-exists", "", "question multi-release META-INF/MANIFEST.MF");
    }

    // Check 4: a small update should not raise the Java version.
    static void javaLevel() throws Exception {
        String old = new Jar("1.0.0").demoClass(8).save("4-java-level/previous");
        new Jar("1.0.1").demoClass(8)
            .save("4-java-level/good-same-java", old, "none");
        // Newer classes in META-INF/versions and module-info do not raise the needed Java version.
        new Jar("1.0.1").demoClass(8).multiRelease().versionedClass(17).moduleInfo("module-info.class")
            .save("4-java-level/good-only-extra-classes-newer", old, "none");
        new Jar("2.0.0").demoClass(17)
            .save("4-java-level/good-big-update", old, "none");
        new Jar("1.0.1").demoClass(17)
            .save("4-java-level/bad-small-update", old, "question java-version");
    }

    // Check 5: the module name should not disappear.
    static void moduleLost() throws Exception {
        String old = new Jar("1.0.0").demoClass(8).moduleInfo("module-info.class").save("5-module/previous");
        new Jar("1.0.1").demoClass(8).moduleInfo("module-info.class")
            .save("5-module/good-kept", old, "none");
        new Jar("1.0.1").demoClass(8).multiRelease().moduleInfo("META-INF/versions/9/module-info.class")
            .save("5-module/good-moved", old, "none");
        new Jar("1.0.1").demoClass(8)
            .save("5-module/bad-lost", old, "question module-name");
        new Jar("1.0.1").demoClass(8).manifest("Automatic-Module-Name", "demo.lib")
            .save("5-module/bad-only-name-left", old, "question module-name");
        new Jar("1.0.1").demoClass(8).manifest("Automatic-Module-Name", "other.lib")
            .save("5-module/bad-name-changed", old, "question module-name");
        new Jar("1.0.1").demoClass(8).moduleInfo("META-INF/versions/9/module-info.class")
            .save("5-module/bad-ignored-by-java", old, "question multi-release;question module-name");
        String oldAuto = new Jar("1.0.0").demoClass(8).manifest("Automatic-Module-Name", "demo.lib")
            .save("5-module/previous-automatic");
        new Jar("1.0.1").demoClass(8)
            .save("5-module/bad-automatic-name-lost", oldAuto, "question module-name");
    }

    // Check 6: a platform should not disappear.
    static void platformLost() throws Exception {
        String old = new Jar("1.0.0").demoClass(8)
            .add("native/linux-x86-64/libdemo-1.0.0.so", elf(ELF_X64, "2.17"))
            .add("native/darwin-aarch64/libdemo-1.0.0.dylib", macho(MAC_ARM64))
            .save("6-platform/previous");
        // Only the version in the file name changed.
        new Jar("1.0.1").demoClass(8)
            .add("native/linux-x86-64/libdemo-1.0.1.so", elf(ELF_X64, "2.17"))
            .add("native/darwin-aarch64/libdemo-1.0.1.dylib", macho(MAC_ARM64))
            .save("6-platform/good-only-file-names-changed", old, "none");
        new Jar("1.0.1").demoClass(8)
            .add("native/linux-x86-64/libdemo-1.0.1.so", elf(ELF_X64, "2.17"))
            .save("6-platform/bad-mac-gone", old, "question platform-gone");
        new Jar("1.0.1").demoClass(8)
            .add("lib/linux64/libdemo.so", elf(ELF_X64, "2.17"))
            .add("lib/osx/arm64/libdemo.dylib", macho(MAC_ARM64))
            .save("6-platform/good-folders-renamed", old, "none");
        String android = new Jar("1.0.0").demoClass(8)
            .add("native/Linux/aarch64/libdemo.so", elf(ELF_ARM64, "2.17"))
            .add("native/Linux-Android/aarch64/libdemo.so", elf(ELF_ARM64, "2.17"))
            .save("6-platform/previous-android");
        new Jar("1.0.1").demoClass(8)
            .add("native/Linux/aarch64/libdemo.so", elf(ELF_ARM64, "2.17"))
            .save("6-platform/bad-android-gone", android, "question platform-gone");
    }

    // Check 7: a native file should not quietly need a newer glibc.
    static void glibc() throws Exception {
        String old = new Jar("1.0.0").demoClass(8)
            .add("native/linux-x86-64/libdemo.so", elf(ELF_X64, "2.4", "2.17")).save("7-glibc/previous");
        // The text GLIBC_2.99 is in the file, but the file does not need it.
        new Jar("1.0.1").demoClass(8)
            .add("native/linux-x86-64/libdemo.so", join(elf(ELF_X64, "2.4", "2.17"), "\0GLIBC_2.99\0".getBytes(StandardCharsets.US_ASCII)))
            .save("7-glibc/good-only-text-changed", old, "none");
        new Jar("1.0.1").demoClass(8)
            .add("native/linux-x86-64/libdemo.so", elf(ELF_X64, "2.4", "2.34"))
            .save("7-glibc/bad-newer-glibc", old, "question glibc-version");
    }

    static class Jar {
        final String version;
        final Map<String, String> manifest = new LinkedHashMap<>();
        final Map<String, byte[]> files = new LinkedHashMap<>();

        Jar(String version) {
            this.version = version;
            manifest.put("Manifest-Version", "1.0");
            add("META-INF/maven/demo/demo-lib/pom.properties",
                ("groupId=demo\nartifactId=demo-lib\nversion=" + version + "\n").getBytes(StandardCharsets.UTF_8));
        }

        Jar add(String name, byte[] data) {
            files.put(name, data);
            return this;
        }

        Jar manifest(String key, String value) {
            manifest.put(key, value);
            return this;
        }

        Jar multiRelease() {
            return manifest("Multi-Release", "true");
        }

        Jar demoClass(int java) throws Exception {
            return add("demo/Demo.class", compile(java, "demo/Demo.class"));
        }

        Jar versionedClass(int java) throws Exception {
            return add("META-INF/versions/" + java + "/demo/Demo.class", compile(java, "demo/Demo.class"));
        }

        Jar moduleInfo(String name) throws Exception {
            return add(name, compile(9, "module-info.class"));
        }

        void save(String name, String previous, String expected) throws IOException {
            String jar = save(name);
            String kind = jar.contains("/good") ? "good" : jar.contains("/ask") ? "ask" : "bad";
            index.add(String.join(",", name.substring(0, 1), kind, jar, previous, expected));
        }

        String save(String name) throws IOException {
            Path file = out.resolve(name + ".jar");
            Files.createDirectories(file.getParent());
            StringBuilder text = new StringBuilder();
            manifest.forEach((k, v) -> text.append(k).append(": ").append(v).append("\r\n"));
            text.append("\r\n");
            try (OutputStream o = Files.newOutputStream(file); ZipOutputStream zip = new ZipOutputStream(o)) {
                write(zip, "META-INF/MANIFEST.MF", text.toString().getBytes(StandardCharsets.UTF_8));
                for (Map.Entry<String, byte[]> e : files.entrySet()) {
                    write(zip, e.getKey(), e.getValue());
                }
            }
            return name + ".jar";
        }

        // A fixed time gives the same JAR on every run.
        static void write(ZipOutputStream zip, String name, byte[] data) throws IOException {
            ZipEntry entry = new ZipEntry(name);
            entry.setTimeLocal(LocalDateTime.of(2026, 1, 1, 0, 0));
            zip.putNextEntry(entry);
            zip.write(data);
            zip.closeEntry();
        }
    }

    static byte[] compile(int java, String wanted) throws Exception {
        Path src = Files.createDirectories(work.resolve("src/demo"));
        Path demo = Files.writeString(src.resolve("Demo.java"), "package demo; public class Demo { public static int answer() { return 42; } }");
        Path module = Files.writeString(work.resolve("src/module-info.java"), "module demo.lib { exports demo; }");
        Path classes = work.resolve("classes-" + java + "-" + wanted.startsWith("module"));
        Path result = classes.resolve(wanted);
        if (!Files.exists(result)) {
            List<String> args = new ArrayList<>(List.of("--release", "" + java, "-Xlint:-options", "-proc:none", "-d", classes.toString(), demo.toString()));
            if (wanted.startsWith("module")) {
                args.add(module.toString());
            }
            int code = ToolProvider.getSystemJavaCompiler().run(null, null, null, args.toArray(new String[0]));
            if (code != 0) {
                throw new IllegalStateException("javac failed for Java " + java);
            }
        }
        return Files.readAllBytes(result);
    }

    /** A Linux library header with a list of the glibc versions it needs. */
    static byte[] elf(int machine, String... glibc) {
        boolean wide = machine == ELF_X64 || machine == ELF_ARM64;
        StringBuilder names = new StringBuilder("\0libc.so.6\0");
        ByteBuffer need = le(16 + 16 * glibc.length);
        need.putShort((short) 1).putShort((short) glibc.length).putInt(1).putInt(16).putInt(0);
        for (int i = 0; i < glibc.length; i++) {
            String name = "GLIBC_" + glibc[i];
            need.putInt(elfHash(name)).putShort((short) 0).putShort((short) (i + 2)).putInt(names.length())
                .putInt(i == glibc.length - 1 ? 0 : 16);
            names.append(name).append('\0');
        }
        byte[] strings = names.toString().getBytes(StandardCharsets.US_ASCII);
        byte[] sectionNames = "\0.dynstr\0.gnu.version_r\0.shstrtab\0".getBytes(StandardCharsets.US_ASCII);
        int head = wide ? 64 : 52;
        int entry = wide ? 64 : 40;
        int needAt = head;
        int stringsAt = needAt + need.capacity();
        int sectionNamesAt = stringsAt + strings.length;
        int table = (sectionNamesAt + sectionNames.length + 7) / 8 * 8;
        ByteBuffer b = le(table + 4 * entry);
        b.put(new byte[] {0x7f, 'E', 'L', 'F', (byte) (wide ? 2 : 1), 1, 1}).position(16);
        b.putShort((short) 3).putShort((short) machine).putInt(1);
        word(b, wide, 0);
        word(b, wide, 0);
        word(b, wide, table);
        b.putInt(machine == ELF_ARM ? 0x05000000 : 0);
        b.putShort((short) head).putShort((short) 0).putShort((short) 0);
        b.putShort((short) entry).putShort((short) 4).putShort((short) 3);
        b.put(need.array()).put(strings).put(sectionNames);
        b.position(table + entry);
        section(b, wide, 1, 3, stringsAt, strings.length, 0, 0);
        section(b, wide, 9, 0x6ffffffe, needAt, need.capacity(), 1, 1);
        section(b, wide, 24, 3, sectionNamesAt, sectionNames.length, 0, 0);
        return b.array();
    }

    static void section(ByteBuffer b, boolean wide, int name, int type, int at, int size, int link, int info) {
        b.putInt(name).putInt(type);
        word(b, wide, 0);
        word(b, wide, 0);
        word(b, wide, at);
        word(b, wide, size);
        b.putInt(link).putInt(info);
        word(b, wide, 1);
        word(b, wide, 0);
    }

    static void word(ByteBuffer b, boolean wide, int value) {
        if (wide) {
            b.putLong(value);
        } else {
            b.putInt(value);
        }
    }

    static int elfHash(String s) {
        int h = 0;
        for (char c : s.toCharArray()) {
            h = (h << 4) + c;
            int g = h & 0xf0000000;
            h = (h ^ (g >>> 24)) & ~g;
        }
        return h;
    }

    /** A Windows library header. */
    static byte[] pe(int machine) {
        boolean wide = machine != PE_X86;
        int optional = wide ? 240 : 224;
        ByteBuffer b = le(512);
        b.put((byte) 'M').put((byte) 'Z').putInt(60, 64).position(64);
        b.put(new byte[] {'P', 'E', 0, 0}).putShort((short) machine).putShort((short) 0);
        b.putInt(0).putInt(0).putInt(0).putShort((short) optional).putShort((short) (wide ? 0x2022 : 0x2102));
        b.putShort((short) (wide ? 0x20b : 0x10b));
        return b.array();
    }

    /** A .NET library header. Data directory 14 points to the .NET part. */
    static byte[] dotnet() {
        ByteBuffer b = le(512).put(pe(PE_X86));
        int optional = 64 + 24;
        b.putInt(optional + 92, 16).putInt(optional + 96 + 14 * 8, 0x2008).putInt(optional + 96 + 14 * 8 + 4, 72);
        return b.array();
    }

    /** A macOS library header for one CPU. */
    static byte[] macho(int cpu) {
        ByteBuffer b = le(32);
        b.putInt(0xfeedfacf).putInt(cpu).putInt(cpu == MAC_X64 ? 3 : 0).putInt(6);
        return b.array();
    }

    /** A macOS library for two CPUs. It starts with the same 4 bytes as a Java class file. */
    static byte[] machoUniversal() {
        ByteBuffer b = ByteBuffer.allocate(192);
        b.putInt(0xcafebabe).putInt(2);
        b.putInt(MAC_X64).putInt(3).putInt(64).putInt(32).putInt(6);
        b.putInt(MAC_ARM64).putInt(0).putInt(128).putInt(32).putInt(6);
        b.position(64).put(macho(MAC_X64)).position(128).put(macho(MAC_ARM64));
        return b.array();
    }

    static ByteBuffer le(int size) {
        return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
    }

    static byte[] join(byte[] a, byte[] b) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.writeBytes(a);
        o.writeBytes(b);
        return o.toByteArray();
    }

    static void deleteTree(Path root) throws IOException {
        try (Stream<Path> all = Files.walk(root)) {
            for (Path p : all.sorted((a, b) -> b.compareTo(a)).toList()) {
                Files.delete(p);
            }
        }
    }
}
