package io.github.diafyx.jarsound;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Compares a JAR with the last release. Most such changes are planned, so these are questions and never errors. */
final class ReleaseComparer {
    private static final Pattern NUMBERS = Pattern.compile("(\\d++)(?:\\.(\\d++))?+.*");
    /** A version in a file name, such as "-1.2.3". It never reads the same digits twice, so long names stay fast. */
    private static final Pattern VERSION_IN_NAME = Pattern.compile("-?(?<!\\d)\\d++(?:\\.\\d++)++");

    private ReleaseComparer() {
    }

    static List<Finding> compare(JarContents before, JarContents now) {
        List<Finding> findings = new ArrayList<>();
        javaVersion(before, now, findings);
        moduleName(before, now, findings);
        platforms(before, now, findings);
        glibc(before, now, findings);
        return findings;
    }

    private static void javaVersion(JarContents before, JarContents now, List<Finding> findings) {
        if (before.javaVersion == 0 || now.javaVersion <= before.javaVersion || bigUpdate(before.version, now.version)) {
            return;
        }
        String update = before.version == null || now.version == null ? "" : " in a small update (" + before.version + " to " + now.version + ")";
        findings.add(question("java-version", now.newestClass,
            "This class needs Java " + now.javaVersion + ". The last release needed Java " + before.javaVersion + "." + (update.isEmpty() ? "" : " That is a change" + update + "."),
            "Users on Java " + before.javaVersion + " get an UnsupportedClassVersionError when this class is used.",
            "If you did not plan this, build with --release " + before.javaVersion + "."));
    }

    /** True if the first or second number changed, like 1.4 to 2.0 or 1.4 to 1.5. If a version is not known: false. */
    static boolean bigUpdate(String before, String now) {
        if (before == null || now == null) {
            return false;
        }
        Matcher a = NUMBERS.matcher(before);
        Matcher b = NUMBERS.matcher(now);
        return a.matches() && b.matches()
            && !(a.group(1).equals(b.group(1)) && String.valueOf(a.group(2)).equals(String.valueOf(b.group(2))));
    }

    private static void moduleName(JarContents before, JarContents now, List<Finding> findings) {
        String old = before.moduleName;
        if (old == null) {
            return;
        }
        String message;
        if (now.moduleName == null) {
            message = "The last release had the module name " + old + ". This JAR has none.";
        } else if (!old.equals("?") && !now.moduleName.equals("?") && !old.equals(now.moduleName)) {
            message = "The module name changed from " + old + " to " + now.moduleName + ".";
        } else if (before.moduleFile && !now.moduleFile) {
            message = "The module-info.class file is gone. Only the name is left in the manifest.";
        } else {
            return;
        }
        findings.add(question("module-name", before.moduleFile ? "module-info.class" : JarContents.MANIFEST, message,
            "Projects that use Java modules may no longer build with this release.",
            "If you did not plan this, put the module file or the name back."));
    }

    private static void platforms(JarContents before, JarContents now, List<Finding> findings) {
        Map<String, String> old = platforms(before);
        Set<String> left = platforms(now).keySet();
        List<String> gone = new ArrayList<>();
        String example = null;
        for (Map.Entry<String, String> e : old.entrySet()) {
            String cpu = e.getKey().substring(e.getKey().lastIndexOf(' ') + 1);
            // A path without a system name could be any of them, so do not ask then.
            if (!left.contains(e.getKey()) && !left.contains(UNKNOWN + " " + cpu)) {
                gone.add(e.getKey());
                example = example == null ? e.getValue() : example;
            }
        }
        if (!gone.isEmpty()) {
            findings.add(question("platform-gone", example,
                "The last release had native files for " + String.join(", ", gone) + ". This JAR does not.",
                "Users on these systems will most likely get an UnsatisfiedLinkError.",
                "If you did not plan this, add the files again. If they moved to another JAR, tell your users."));
        }
    }

    private static final String UNKNOWN = "Linux or Unix";

    /** For example "Linux x86_64", with one file as an example. The CPU comes from the file, not from its name. */
    private static Map<String, String> platforms(JarContents jar) {
        Map<String, String> found = new LinkedHashMap<>();
        jar.natives.forEach((name, file) -> {
            for (String cpu : file.cpus()) {
                found.putIfAbsent(system(name, file) + " " + cpu, name);
            }
        });
        return found;
    }

    private static String system(String name, NativeFile file) {
        String unix = PathPlatform.read(name).system();
        return switch (file.format()) {
            case WINDOWS -> "Windows";
            case MACOS -> "macOS";
            case ELF -> unix == null ? UNKNOWN : unix;
        };
    }

    private static void glibc(JarContents before, JarContents now, List<Finding> findings) {
        Map<String, Glibc> old = new LinkedHashMap<>();
        before.glibc.forEach((name, version) -> old.merge(withoutVersion(name), version, (a, b) -> a.compareTo(b) > 0 ? a : b));
        List<String> changes = new ArrayList<>();
        Set<String> systems = new LinkedHashSet<>();
        String example = null;
        for (Map.Entry<String, Glibc> e : now.glibc.entrySet()) {
            Glibc was = old.get(withoutVersion(e.getKey()));
            if (was != null && e.getValue().compareTo(was) > 0) {
                changes.add(e.getKey() + " (" + was + " to " + e.getValue() + ")");
                systems.addAll(Glibc.lost(was, e.getValue()));
                example = example == null ? e.getKey() : example;
            }
        }
        if (!changes.isEmpty()) {
            findings.add(question("glibc-version", example,
                "Linux files need a newer glibc than before: " + String.join(", ", changes) + ".",
                systems.isEmpty() ? "Users with an older Linux cannot load these files."
                    : "Some systems that worked before cannot load these files, such as " + String.join(", ", systems) + ".",
                "If you did not plan this, build on an older Linux, as you did before."));
        }
    }

    static String withoutVersion(String name) {
        return VERSION_IN_NAME.matcher(name).replaceAll("");
    }

    private static Finding question(String rule, String file, String message, String why, String fix) {
        return new Finding(Finding.Level.QUESTION, rule, file, message, why, fix);
    }
}
