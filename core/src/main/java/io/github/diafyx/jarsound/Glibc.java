package io.github.diafyx.jarsound;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The oldest glibc (the C library of most Linux systems) that a Linux file can load with. */
public record Glibc(int major, int minor) implements Comparable<Glibc> {
    private static final Pattern NAME = Pattern.compile("GLIBC_(\\d{1,3})\\.(\\d{1,4})(?:\\.\\d+)*");
    private static final int VERSION_NEEDS = 0x6ffffffe;
    private static final int WEAK = 2;
    /** For the whole file. Real files need far fewer steps. This stops files that were made to keep a reader busy forever. */
    private static final int MAX_STEPS = 100_000;
    private static final int MAX_NAME = 1000;
    private static final Object[][] SYSTEMS = {
        {"RHEL 7", 17}, {"Ubuntu 18.04", 27}, {"RHEL 8", 28}, {"Ubuntu 20.04", 31}, {"Debian 11", 31},
        {"RHEL 9", 34}, {"Ubuntu 22.04", 35}, {"Debian 12", 36}, {"Ubuntu 24.04", 39}, {"RHEL 10", 39},
    };

    /** Reads the list of needed versions in an ELF file. Returns null if there is none. */
    public static Glibc read(byte[] file) {
        try {
            ByteBuffer b = ByteBuffer.wrap(file).order(file[5] == 1 ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
            boolean wide = file[4] == 2;
            int table = number(b, wide ? 40 : 32, wide);
            int size = b.getShort(wide ? 58 : 46) & 0xffff;
            int count = b.getShort(wide ? 60 : 48) & 0xffff;
            Glibc highest = null;
            int[] steps = {0};
            for (int i = 0; table != 0 && i < count; i++) {
                int section = table + i * size;
                if (b.getInt(section + 4) != VERSION_NEEDS) {
                    continue;
                }
                int needs = number(b, section + (wide ? 24 : 16), wide);
                int strings = table + b.getInt(section + (wide ? 40 : 24)) * size;
                int stringsAt = number(b, strings + (wide ? 24 : 16), wide);
                highest = highest(b, needs, b.getInt(section + (wide ? 44 : 28)), stringsAt, steps);
            }
            return highest;
        } catch (IndexOutOfBoundsException | IllegalArgumentException | ArithmeticException e) {
            return null; // cut off or damaged
        }
    }

    private static Glibc highest(ByteBuffer b, int need, int libraries, int stringsAt, int[] steps) {
        Glibc highest = null;
        for (int i = 0; i < libraries; i++) {
            countStep(steps);
            int entry = need + b.getInt(need + 8);
            int entries = b.getShort(need + 2) & 0xffff;
            for (int j = 0; j < entries; j++) {
                countStep(steps);
                boolean weak = (b.getShort(entry + 4) & WEAK) != 0; // the file also loads without it
                Glibc version = weak ? null : parse(text(b, stringsAt + b.getInt(entry + 8)));
                if (version != null && (highest == null || version.compareTo(highest) > 0)) {
                    highest = version;
                }
                int next = b.getInt(entry + 12);
                if (next == 0) {
                    break; // the last one
                }
                entry += next;
            }
            int next = b.getInt(need + 12);
            if (next == 0) {
                break;
            }
            need += next;
        }
        return highest;
    }

    private static void countStep(int[] steps) {
        if (++steps[0] > MAX_STEPS) {
            throw new IllegalArgumentException("too many entries");
        }
    }

    private static Glibc parse(String name) {
        if (name.equals("GLIBC_ABI_DT_RELR")) {
            return new Glibc(2, 36); // first version that knows this
        }
        Matcher m = NAME.matcher(name);
        return m.matches() ? new Glibc(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))) : null;
    }

    private static String text(ByteBuffer b, int at) {
        int end = at;
        while (b.get(end) != 0) {
            if (++end - at > MAX_NAME) {
                throw new IllegalArgumentException("name too long");
            }
        }
        return new String(Arrays.copyOfRange(b.array(), at, end), StandardCharsets.US_ASCII);
    }

    private static int number(ByteBuffer b, int at, boolean wide) {
        return wide ? Math.toIntExact(b.getLong(at)) : b.getInt(at);
    }

    /** Well known systems that could load the old file but not the new one. */
    static List<String> lost(Glibc before, Glibc now) {
        List<String> names = new ArrayList<>();
        for (Object[] s : SYSTEMS) {
            Glibc system = new Glibc(2, (Integer) s[1]);
            if (system.compareTo(before) >= 0 && system.compareTo(now) < 0) {
                names.add((String) s[0]);
            }
        }
        return names;
    }

    @Override
    public int compareTo(Glibc other) {
        return major != other.major ? Integer.compare(major, other.major) : Integer.compare(minor, other.minor);
    }

    @Override
    public String toString() {
        return major + "." + minor;
    }
}
