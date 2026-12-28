package io.github.diafyx.jarsound;

import java.util.List;

/** One thing the tool wants to tell the author. The rule names never change, so other tools can use them. */
public record Finding(Level level, String rule, String file, String message, String why, String fix) {
    /** An error is a mistake. A question may be on purpose. */
    public enum Level { ERROR, QUESTION }

    /** The text for people, line by line. */
    public List<String> lines() {
        return List.of(level + " " + rule + "  " + clean(file), "  " + clean(message), "  Why: " + clean(why), "  Fix: " + clean(fix));
    }

    /** File names come from the JAR, so they could hold codes that change the terminal. */
    static String clean(String s) {
        return s.replaceAll("\\p{Cntrl}", "?");
    }
}
