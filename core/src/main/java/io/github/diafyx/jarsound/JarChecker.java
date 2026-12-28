package io.github.diafyx.jarsound;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Checks one JAR, alone or against the release before it. */
public final class JarChecker {
    /** The names of all rules. */
    public static final Set<String> RULES = Collections.unmodifiableSet(new LinkedHashSet<>(List.of(
        "native-platform", "native-ending", "multi-release", "java-version", "module-name", "platform-gone", "glibc-version")));

    private JarChecker() {
    }

    /** @param previous the JAR of the last release, or null */
    public static List<Finding> check(Path jar, Path previous) throws IOException {
        JarContents now = JarContents.read(jar);
        List<Finding> findings = new ArrayList<>();
        now.natives.forEach((name, file) -> {
            Finding wrong = checkPlatform(name, file);
            if (wrong == null) {
                wrong = checkEnding(name, file, now.natives);
            }
            if (wrong != null) {
                findings.add(wrong);
            }
        });
        checkMultiRelease(now, findings);
        if (previous != null) {
            findings.addAll(ReleaseComparer.compare(JarContents.read(previous), now));
        }
        return findings;
    }

    private static Finding checkPlatform(String name, NativeFile file) {
        PathPlatform path = PathPlatform.read(name);
        if (path.format() != null && path.format() != file.format()) {
            return platform(name, "The path is for " + system(path.format()) + ", but this is " + file.format().text + ".");
        }
        if (path.cpu() != null && !file.cpus().isEmpty() && !file.cpus().contains(path.cpu())) {
            return platform(name, "The path is for " + path.cpu() + ", but the file is for " + String.join(" and ", file.cpus()) + ".");
        }
        if (path.bits() != 0 && file.bits() != 0 && path.bits() != file.bits()) {
            return platform(name, "The path is for " + path.bits() + "-bit, but the file is " + file.bits() + "-bit.");
        }
        return null;
    }

    private static Finding platform(String name, String message) {
        return new Finding(Finding.Level.ERROR, "native-platform", name, message,
            "The library cannot load on the system it was meant for.",
            "Put the right file in this place, or move this file to the folder it belongs in.");
    }

    /**
     * Some projects load a Windows file named .so on purpose, with their own loader.
     * So this is an error only if the JAR names another file for the same system in the normal way.
     */
    private static Finding checkEnding(String name, NativeFile file, Map<String, NativeFile> natives) {
        String ending = ending(name);
        // A macOS file may end in .so, so that is not reported.
        String wanted = switch (file.format()) {
            case WINDOWS -> List.of("so", "dylib", "jnilib").contains(ending) ? "dll" : null;
            case MACOS -> ending.equals("dll") ? "dylib" : null;
            case ELF -> List.of("dll", "dylib", "jnilib").contains(ending) ? "so" : null;
        };
        if (wanted == null) {
            return null;
        }
        boolean normalNameUsed = natives.entrySet().stream()
            .anyMatch(e -> e.getValue().format() == file.format() && ending(e.getKey()).equals(wanted));
        String message = "This is " + file.format().text + ", but its name ends in ." + ending + ".";
        if (normalNameUsed) {
            return new Finding(Finding.Level.ERROR, "native-ending", name, message,
                "Other files for this system in the JAR end in ." + wanted + ", so this one will most likely not be found.",
                "Rename the file so that it ends in ." + wanted + ".");
        }
        return new Finding(Finding.Level.QUESTION, "native-ending", name, message,
            "Java looks for ." + wanted + " files on this system, unless your own code loads this name.",
            "If your code does not ask for this name, rename the file so that it ends in ." + wanted + ".");
    }

    private static String ending(String name) {
        return name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }

    /**
     * Without the setting, Java ignores META-INF/versions. That is an error only if a class is then missing.
     * Often these files come from a library that was copied into the JAR, and the normal copy still works.
     */
    private static void checkMultiRelease(JarContents jar, List<Finding> findings) {
        if (jar.multiRelease && jar.versionedFiles == 0) {
            // JDK 9 and 10 cannot use classes for Java 11 or newer, so then the crash hurts nobody.
            boolean usedByOldJdk = jar.javaVersion > 0 && jar.javaVersion <= 10;
            findings.add(new Finding(usedByOldJdk ? Finding.Level.ERROR : Finding.Level.QUESTION, "multi-release", JarContents.MANIFEST,
                "The manifest says Multi-Release: true, but META-INF/versions has no files.",
                usedByOldJdk ? "The compiler in JDK 9 and 10.0.1 crashes when it reads such a JAR. Running the library still works."
                    : "The setting does nothing here. Maybe some files are missing.",
                "Remove the Multi-Release line, or add the missing files."));
        }
        if (jar.multiRelease || jar.versionedFiles == 0) {
            return;
        }
        String message = "META-INF/versions has " + jar.versionedFiles + (jar.versionedFiles == 1 ? " file" : " files")
            + ", but the manifest does not say Multi-Release: true.";
        String fix = "Add the line Multi-Release: true to the manifest, or remove the files.";
        int missing = jar.onlyVersioned.size();
        if (missing > 0) {
            findings.add(new Finding(Finding.Level.ERROR, "multi-release", JarContents.MANIFEST, message,
                "Java ignores these files, and " + missing + (missing == 1 ? " class exists" : " classes exist")
                    + " only there, such as " + jar.onlyVersioned.get(0) + ".", fix));
        } else {
            findings.add(new Finding(Finding.Level.QUESTION, "multi-release", JarContents.MANIFEST, message,
                "Java ignores these files. No class is missing, so the library still works, but without what these files add.", fix));
        }
    }

    private static String system(NativeFile.Format format) {
        return switch (format) {
            case ELF -> "Linux or Unix";
            case WINDOWS -> "Windows";
            case MACOS -> "macOS";
        };
    }
}
