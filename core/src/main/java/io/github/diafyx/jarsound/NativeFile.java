package io.github.diafyx.jarsound;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Set;
import java.util.TreeSet;

/** What the header of a native file says. An empty CPU set means: not known, so say nothing about it. */
public record NativeFile(Format format, Set<String> cpus, int bits) {
    public enum Format {
        ELF("a Linux or Unix file"), WINDOWS("a Windows file"), MACOS("a macOS file");

        final String text;

        Format(String text) {
            this.text = text;
        }
    }

    /** Reads the first bytes of a file. Returns null if it is not a native file. */
    public static NativeFile read(byte[] data) {
        try {
            ByteBuffer b = ByteBuffer.wrap(data);
            if (data.length < 20) {
                return null;
            }
            int magic = b.getInt(0);
            if (magic == 0x7f454c46) {
                return elf(b);
            }
            if (data[0] == 'M' && data[1] == 'Z') {
                return windows(b.order(ByteOrder.LITTLE_ENDIAN));
            }
            return macos(b, magic);
        } catch (IndexOutOfBoundsException e) {
            return null; // cut off or damaged
        }
    }

    private static NativeFile elf(ByteBuffer b) {
        boolean little = b.get(5) == 1;
        b.order(little ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
        String cpu = switch (b.getShort(18) & 0xffff) {
            case 3 -> "x86";
            case 62 -> "x86_64";
            case 40 -> "arm";
            case 183 -> "aarch64";
            case 20 -> "ppc";
            case 21 -> "ppc64";
            case 22 -> b.get(4) == 2 ? "s390x" : "s390";
            case 243 -> b.get(4) == 2 ? "riscv64" : "riscv32";
            case 258 -> b.get(4) == 2 ? "loongarch64" : "loongarch32";
            case 43 -> "sparcv9";
            case 2, 18 -> "sparc";
            case 50 -> "ia64";
            default -> null;
        };
        return new NativeFile(Format.ELF, cpu == null ? Set.of() : Set.of(cpu), b.get(4) == 2 ? 64 : 32);
    }

    private static NativeFile windows(ByteBuffer b) {
        int pe = b.getInt(60);
        if (b.getInt(pe) != 0x00004550) {
            return null; // an old DOS program
        }
        int machine = b.getShort(pe + 4) & 0xffff;
        int optional = pe + 24;
        boolean wide = b.getShort(optional) == 0x20b;
        int count = b.getInt(optional + (wide ? 108 : 92));
        int dotnet = optional + (wide ? 112 : 96) + 14 * 8;
        if (count > 14 && b.getInt(dotnet) != 0) {
            return new NativeFile(Format.WINDOWS, Set.of(), 0); // .NET code can run on any CPU
        }
        String cpu = switch (machine) {
            case 0x14c -> "x86";
            case 0x8664 -> "x86_64";
            case 0xaa64 -> "aarch64";
            case 0x1c0, 0x1c4 -> "arm";
            case 0x200 -> "ia64";
            default -> null;
        };
        return new NativeFile(Format.WINDOWS, cpu == null ? Set.of() : Set.of(cpu), wide ? 64 : 32);
    }

    private static NativeFile macos(ByteBuffer b, int magic) {
        switch (magic) {
            case 0xfeedface, 0xfeedfacf -> b.order(ByteOrder.BIG_ENDIAN);
            case 0xcefaedfe, 0xcffaedfe -> b.order(ByteOrder.LITTLE_ENDIAN);
            case 0xcafebabe -> {
                int count = b.getInt(4);
                // A Java class file starts with the same bytes. There this number is at least 45.
                if (count < 1 || count > 20) {
                    return null;
                }
                Set<String> cpus = new TreeSet<>();
                for (int i = 0; i < count; i++) {
                    String cpu = macCpu(b.getInt(8 + i * 20));
                    if (cpu == null) {
                        return new NativeFile(Format.MACOS, Set.of(), 0);
                    }
                    cpus.add(cpu);
                }
                return new NativeFile(Format.MACOS, cpus, 0);
            }
            default -> {
                return null;
            }
        }
        String cpu = macCpu(b.getInt(4));
        boolean wide = magic == 0xfeedfacf || magic == 0xcffaedfe;
        return new NativeFile(Format.MACOS, cpu == null ? Set.of() : Set.of(cpu), wide ? 64 : 32);
    }

    private static String macCpu(int type) {
        return switch (type) {
            case 7 -> "x86";
            case 0x01000007 -> "x86_64";
            case 12 -> "arm";
            case 0x0100000c -> "aarch64";
            case 18 -> "ppc";
            case 0x01000012 -> "ppc64";
            default -> null;
        };
    }
}
