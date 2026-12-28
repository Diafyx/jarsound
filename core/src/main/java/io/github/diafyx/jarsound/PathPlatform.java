package io.github.diafyx.jarsound;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The system and CPU that a path inside a JAR promises, such as "linux-x86-64/libdemo.so".
 * Projects name folders in many ways. When a name is not clear, the value is null (or 0) and no check is made.
 */
public record PathPlatform(NativeFile.Format format, String system, String cpu, int bits) {
    private static final String START = "(?<![a-z0-9])";
    private static final String END = "(?![a-z0-9])";
    private static final Pattern SYSTEM = Pattern.compile(START
        + "(?:(linux|android|freebsd|openbsd|netbsd|dragonflybsd|sunos|solaris|aix)"
        + "|(windows|win)"
        + "|(darwin|mac[-_]?os(?:[-_]?x(?![0-9]))?|mac|osx))"
        + "(?:[-_]?(64|32)(?![0-9a-z]))?(?![a-wyz])");
    private static final String[][] CPUS = {
        {"aarch64", "aarch[-_]?64|arm[-_]?64(?:[-_]?v[89][a-z]?|e|ec)?|arm[-_]?v8a?(?![-_]?(?:32|l))"},
        {"arm", "arm(?:[-_]?v[5-8][a-z0-9]*|el|hf|32|eabi[a-z0-9]*)?"},
        {"x86_64", "x86[-_]64h?|x8664|amd[-_]?64|x64"},
        {"x86", "x86(?:[-_]32)?|i[3-6]86|ia32"},
        {"ppc64", "(?:ppc|powerpc)[-_]?64(?:le|el)?"},
        {"ppc", "(?:ppc|powerpc)(?:32)?"},
        {"s390x", "s390x"},
        {"riscv64", "riscv[-_]?64"},
        {"loongarch64", "loong(?:arch)?[-_]?64"},
        {"ia64", "ia64"},
        {"sparcv9", "sparcv9|sparc64"},
    };
    private static final Pattern[] CPU_PATTERNS = new Pattern[CPUS.length];

    static {
        for (int i = 0; i < CPUS.length; i++) {
            CPU_PATTERNS[i] = Pattern.compile(START + "(?:" + CPUS[i][1] + ")" + END);
        }
    }

    public static PathPlatform read(String path) {
        String[] parts = path.toLowerCase(Locale.ROOT).split("/");
        NativeFile.Format format = null;
        String name = null;
        String cpu = null;
        int bits = 0;
        boolean cpuDone = false;
        String cpuPart = "";
        // The folder closest to the file wins. The file name itself is only used when no folder helps.
        for (int n = 0; n < parts.length && !(cpuDone && format != null); n++) {
            boolean fileName = n == parts.length - 1;
            String part = fileName ? parts[n] : parts[parts.length - 2 - n];
            Matcher system = SYSTEM.matcher(part);
            boolean systemHere = system.find();
            if (systemHere) {
                if (format == null) {
                    format = system.group(1) != null ? NativeFile.Format.ELF
                        : system.group(2) != null ? NativeFile.Format.WINDOWS : NativeFile.Format.MACOS;
                    name = format == NativeFile.Format.ELF ? unixName(system.group(1), part) : null;
                }
                boolean win32 = system.group(2) != null && "32".equals(system.group(4)); // used for all Windows
                if (system.group(4) != null && !win32 && bits == 0) {
                    bits = Integer.parseInt(system.group(4));
                }
                part = system.replaceAll(" ");
            }
            if (cpuDone) {
                continue;
            }
            Set<String> found = cpus(part);
            if (fileName && !systemHere) {
                found.remove("arm"); // could be part of the library's own name
                found.remove("x86");
            }
            if (!found.isEmpty()) {
                cpuDone = true;
                cpu = found.size() == 1 ? found.iterator().next() : null;
                cpuPart = part;
            }
        }
        if ("ppc".equals(cpu)) {
            cpu = null; // often used for 64-bit files too
        }
        // "x86/libdemo64.so" and "com/arm/demo/libdemo.so" do not promise a 32-bit file.
        if ("x86".equals(cpu) || "arm".equals(cpu)) {
            boolean has64 = Pattern.compile("64(?![0-9])").matcher(path.replace(cpuPart, "")).find();
            if (has64 || "arm".equals(cpu) && format == null && cpuPart.strip().equals("arm")) {
                cpu = null;
            }
        }
        return new PathPlatform(format, name, cpu, cpu == null ? bits : 0);
    }

    private static String unixName(String found, String part) {
        if (part.contains("android")) {
            return "Android"; // also for "linux-android"
        }
        return switch (found) {
            case "linux" -> part.contains("musl") || part.contains("alpine") ? "Linux (musl)" : "Linux";
            case "sunos", "solaris" -> "Solaris";
            case "aix" -> "AIX";
            case "freebsd" -> "FreeBSD";
            case "openbsd" -> "OpenBSD";
            case "netbsd" -> "NetBSD";
            case "dragonflybsd" -> "DragonFly BSD";
            default -> found;
        };
    }

    private static Set<String> cpus(String part) {
        Set<String> found = new LinkedHashSet<>();
        for (int i = 0; i < CPUS.length; i++) {
            Matcher m = CPU_PATTERNS[i].matcher(part);
            if (m.find()) {
                found.add(CPUS[i][0]);
                part = m.replaceAll(" ");
            }
        }
        return found;
    }
}
