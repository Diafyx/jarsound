package io.github.diafyx.jarsound;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The command line tool. */
public final class Main {
    private static final String HELP = """
        jarsound: is your JAR sound? Checks a JAR for packing mistakes before you publish it.

        Use: java -jar jarsound.jar [--json] [--off RULE] FILE.jar ...
             java -jar jarsound.jar [--json] [--off RULE] --previous OLD.jar NEW.jar

          --json       print the result as JSON
          --previous   the JAR of your last release, to compare with
          --off RULE   turn one rule off, can be used more than once
          --version    show the version
          --help       show this text

        Rules: native-platform, native-ending, multi-release
        Rules that need --previous: java-version, module-name, platform-gone, glibc-version
        An ERROR is a mistake. A QUESTION may be on purpose, please check it.
        Exit code: 0 no errors, 1 errors found, 2 a file could not be checked
        """;

    private Main() {
    }

    public static void main(String[] args) {
        PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
        int code = run(args, out, System.err);
        out.flush();
        System.exit(code);
    }

    static int run(String[] args, PrintStream out, PrintStream err) {
        boolean json = false;
        Set<String> off = new HashSet<>();
        List<String> files = new ArrayList<>();
        String previous = null;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--help", "-h" -> {
                    out.print(HELP);
                    return 0;
                }
                case "--version" -> {
                    // It is in the manifest, so it is only there in the finished JAR.
                    String version = Main.class.getPackage().getImplementationVersion();
                    out.println("jarsound " + (version == null ? "(unknown version)" : version));
                    return 0;
                }
                case "--json" -> json = true;
                case "--previous" -> {
                    if (++i >= args.length || previous != null) {
                        err.println("Use --previous once, with one JAR after it.");
                        return 2;
                    }
                    previous = args[i];
                }
                case "--off" -> {
                    String rule = ++i < args.length ? args[i] : "";
                    if (!JarChecker.RULES.contains(rule)) {
                        err.println("Unknown rule: \"" + rule + "\". Use --help to see the rules.");
                        return 2;
                    }
                    off.add(rule);
                }
                default -> {
                    if (args[i].startsWith("-")) {
                        err.println("Unknown option: " + args[i] + ". Use --help.");
                        return 2;
                    }
                    files.add(args[i]);
                }
            }
        }
        if (files.isEmpty()) {
            err.print(HELP);
            return 2;
        }
        if (previous != null && files.size() != 1) {
            err.println("With --previous, give exactly one new JAR.");
            return 2;
        }
        boolean failed = false;
        boolean errors = false;
        List<String> jsonJars = new ArrayList<>();
        for (String file : files) {
            try {
                List<Finding> findings = new ArrayList<>(JarChecker.check(Path.of(file), previous == null ? null : Path.of(previous)));
                findings.removeIf(f -> off.contains(f.rule()));
                errors |= findings.stream().anyMatch(f -> f.level() == Finding.Level.ERROR);
                if (json) {
                    jsonJars.add(json(file, findings));
                } else {
                    print(file, findings, out);
                }
            } catch (IOException | InvalidPathException e) {
                failed = true;
                String reason = e.getClass().getSimpleName() + ": " + e.getMessage();
                err.println("Cannot check " + Finding.clean(file) + ": " + Finding.clean(reason));
                jsonJars.add("{\"jar\":" + quote(file) + ",\"failed\":" + quote(reason) + ",\"findings\":[]}");
            }
        }
        if (json) {
            out.println("{\"format\":1,\"jars\":[" + String.join(",", jsonJars) + "]}");
        }
        return failed ? 2 : errors ? 1 : 0;
    }

    private static void print(String file, List<Finding> findings, PrintStream out) {
        if (findings.isEmpty()) {
            out.println(Finding.clean(file) + ": no problems found");
            return;
        }
        out.println(Finding.clean(file) + ": " + count(findings, Finding.Level.ERROR, "error") + ", " + count(findings, Finding.Level.QUESTION, "question"));
        for (Finding f : findings) {
            out.println();
            f.lines().forEach(line -> out.println("  " + line));
        }
        out.println();
    }

    private static String count(List<Finding> findings, Finding.Level level, String word) {
        long n = findings.stream().filter(f -> f.level() == level).count();
        return n + " " + word + (n == 1 ? "" : "s");
    }

    private static String json(String file, List<Finding> findings) {
        List<String> list = new ArrayList<>();
        for (Finding f : findings) {
            list.add("{\"level\":" + quote(f.level().name().toLowerCase(java.util.Locale.ROOT)) + ",\"rule\":" + quote(f.rule())
                + ",\"file\":" + quote(f.file()) + ",\"message\":" + quote(f.message())
                + ",\"why\":" + quote(f.why()) + ",\"fix\":" + quote(f.fix()) + "}");
        }
        return "{\"jar\":" + quote(file) + ",\"findings\":[" + String.join(",", list) + "]}";
    }

    private static String quote(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') {
                b.append('\\').append(c);
            } else if (c < 0x20 || c >= 0x7f) {
                b.append(String.format("\\u%04x", (int) c));
            } else {
                b.append(c);
            }
        }
        return b.append('"').toString();
    }
}
