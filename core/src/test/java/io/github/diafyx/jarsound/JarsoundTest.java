package io.github.diafyx.jarsound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/** Compares the tool with the answers in index.csv, and tests how paths and the command line are read. */
class JarsoundTest {
    private static final Path FOLDER = Path.of("target", "testjars");

    @BeforeAll
    static void makeJars() throws Exception {
        MakeTestJars.main(new String[] {FOLDER.toString()});
    }

    @TestFactory
    List<DynamicTest> jars() throws Exception {
        List<DynamicTest> tests = new ArrayList<>();
        for (String line : Files.readAllLines(FOLDER.resolve("index.csv")).stream().skip(1).toList()) {
            String[] c = line.split(",", -1);
            tests.add(dynamicTest(c[2], () -> {
                List<Finding> found = JarChecker.check(FOLDER.resolve(c[2]), c[3].isEmpty() ? null : FOLDER.resolve(c[3]));
                boolean withFile = Integer.parseInt(c[0]) <= 3;
                String actual = found.isEmpty() ? "none" : found.stream()
                    .map(f -> f.level().name().toLowerCase(Locale.ROOT) + " " + f.rule() + (withFile ? " " + f.file() : ""))
                    .collect(Collectors.joining(";"));
                assertEquals(c[4], actual);
            }));
        }
        return tests;
    }

    @TestFactory
    List<DynamicTest> paths() {
        List<DynamicTest> tests = new ArrayList<>();
        String[][] cases = {
            {"linux-x86/libhidapi.so", "ELF x86 0"},
            {"com/sun/jna/win32-x86-64/jnidispatch.dll", "WINDOWS x86_64 0"},
            {"win32/demo.dll", "WINDOWS null 0"},
            {"win64/demo.dll", "WINDOWS null 64"},
            {"natives/linux_32/libjssc.so", "ELF null 32"},
            {"natives/linux_64/libjssc.so", "ELF null 64"},
            {"Linux/armv8_32/libdemo.so", "ELF arm 0"},
            {"Linux/armv8_64/libdemo.so", "ELF aarch64 0"},
            {"Linux/armv7hf/libdemo.so", "ELF arm 0"},
            {"native/linux/ARM_64/libdemo.so", "ELF aarch64 0"},
            {"lib/arm64-v8a/libdemo.so", "null aarch64 0"},
            {"lib/armeabi-v7a/libdemo.so", "null arm 0"},
            {"META-INF/native/libnetty_tcnative_osx_aarch_64.jnilib", "MACOS aarch64 0"},
            {"META-INF/native/libnetty_tcnative_linux_x86_64.so", "ELF x86_64 0"},
            {"libs/mac_os_x/libjSSC-2.8_ppc64.jnilib", "MACOS ppc64 0"},
            {"native/macos-x86_64/libdemo.dylib", "MACOS x86_64 0"},
            {"native/macosx-x86/libdemo.dylib", "MACOS x86 0"},
            {"libduckdb_java.so_windows_amd64", "WINDOWS x86_64 0"},
            {"libduckdb_java.so_osx_universal", "MACOS null 0"},
            {"x86/libdemo64.so", "null null 0"},
            {"com/arm/demo/libdemo.so", "null null 0"},
            {"demo/libcharm.so", "null null 0"},
            {"demo/libarm_compute.so", "null null 0"},
            {"demo/darwin/libdemo.dylib", "MACOS null 0"},
            {"demo/twin/window/libdemo.so", "null null 0"},
            {"natives/linux_ppc/libjssc.so", "ELF null 0"},
            {"linux-x86_64-aarch64/libdemo.so", "ELF null 0"},
        };
        for (String[] c : cases) {
            PathPlatform p = PathPlatform.read(c[0]);
            tests.add(dynamicTest(c[0], () -> assertEquals(c[1], p.format() + " " + p.cpu() + " " + p.bits())));
        }
        return tests;
    }

    @Test
    void commandLine() {
        String good = FOLDER.resolve("2-file-ending/good.jar").toString();
        String bad = FOLDER.resolve("2-file-ending/bad-windows-file-named-so.jar").toString();
        same("exit good", "0", "" + run(good));
        same("exit bad", "1", "" + run(bad));
        same("exit bad, rule off", "0", "" + run("--off", "native-ending", bad));
        same("exit question only", "0", "" + run(FOLDER.resolve("2-file-ending/ask-only-windows-file-named-so.jar").toString()));
        String old = FOLDER.resolve("4-java-level/previous.jar").toString();
        String raised = FOLDER.resolve("4-java-level/bad-small-update.jar").toString();
        same("exit with previous", "0", "" + run("--previous", old, raised));
        same("exit previous missing", "2", "" + run(raised, "--previous"));
        same("exit previous with two JARs", "2", "" + run("--previous", old, raised, good));
        same("systems lost", "[Ubuntu 18.04, RHEL 8, Ubuntu 20.04, Debian 11]", "" + Glibc.lost(new Glibc(2, 18), new Glibc(2, 34)));
        same("exit missing file", "2", "" + run("no-such-file.jar"));
        same("exit not a JAR", "2", "" + run(FOLDER.resolve("index.csv").toString()));
        same("exit unknown rule", "2", "" + run("--off", "nonsense", good));
        same("exit no files", "2", "" + run());
        same("exit version", "0", "" + run("--version"));
        same("damaged native file", "null", "" + NativeFile.read(new byte[] {'M', 'Z', 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0}));
    }

    static int run(String... args) {
        PrintStream quiet = new PrintStream(new ByteArrayOutputStream());
        return Main.run(args, quiet, quiet);
    }

    /** A native file whose list of needed versions points back to itself and claims to have two billion entries. */
    @Test
    void endlessListStops() {
        byte[] file = MakeTestJars.elf(MakeTestJars.ELF_X64, "2.17");
        assertEquals("2.17", String.valueOf(Glibc.read(file)));
        ByteBuffer b = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
        int table = (int) b.getLong(40);
        for (int i = 0; i < b.getShort(60); i++) {
            int section = table + i * b.getShort(58);
            if (b.getInt(section + 4) == 0x6ffffffe) {
                int need = (int) b.getLong(section + 24);
                b.putInt(section + 44, Integer.MAX_VALUE);
                b.putShort(need + 2, (short) 0xffff);
                assertTimeoutPreemptively(Duration.ofSeconds(5), () -> Glibc.read(file), "zero as the next step");
                // One byte forward and one byte back would also never end.
                b.putInt(need + b.getInt(need + 8) + 12, 1);
                assertTimeoutPreemptively(Duration.ofSeconds(5), () -> Glibc.read(file), "tiny steps");
            }
        }
    }

    /** The limit must count every step in the file, also in empty lists and when many lists are short enough alone. */
    @Test
    void stepsAreCountedForTheWholeFile() {
        byte[] file = MakeTestJars.elf(MakeTestJars.ELF_X64, "2.17", "2.18");
        ByteBuffer b = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
        int section = (int) b.getLong(40) + 2 * b.getShort(58);
        assertEquals(0x6ffffffe, b.getInt(section + 4));
        int need = (int) b.getLong(section + 24);
        // One list with 50,000 steps between two entries, read again for each of 65,535 sections.
        b.putShort(need + 2, (short) 50_000);
        b.putInt(need + 16 + 12, 16).putInt(need + 32 + 12, -16);
        b.putLong(40, section).putShort(58, (short) 0).putShort(60, (short) 0xffff);
        assertTimeoutPreemptively(Duration.ofSeconds(3), () -> Glibc.read(file), "many lists");
        // Two billion libraries without entries.
        b.putInt(section + 44, Integer.MAX_VALUE);
        b.putShort(need + 2, (short) 0).putInt(need + 12, 16);
        b.putShort(need + 16 + 2, (short) 0).putInt(need + 16 + 12, -16);
        assertTimeoutPreemptively(Duration.ofSeconds(3), () -> Glibc.read(file), "empty lists");
    }

    @Test
    void longNumbersAreReadQuickly() {
        String digits = "1".repeat(60_000);
        assertTimeoutPreemptively(Duration.ofSeconds(3), () -> ReleaseComparer.withoutVersion(digits + ".so"), "file name");
        assertTimeoutPreemptively(Duration.ofSeconds(3), () -> ReleaseComparer.bigUpdate(digits + "\n", "1.0"), "version");
        assertEquals("a/lib.so", ReleaseComparer.withoutVersion("a/lib-1.2.3.so"));
        assertEquals("lib5.so", ReleaseComparer.withoutVersion("lib5-3.1.so"));
        assertEquals("lib64/x2.so", ReleaseComparer.withoutVersion("lib64/x2.so"));
        assertEquals("[false, true, true, false]", List.of(ReleaseComparer.bigUpdate("1.4.0", "1.4.1"), ReleaseComparer.bigUpdate("1.4", "1.5"),
            ReleaseComparer.bigUpdate("1.4", "2.0"), ReleaseComparer.bigUpdate("7", "7-beta")).toString());
    }

    @Test
    void hugeManifestIsRefused() throws Exception {
        Path jar = FOLDER.resolve("huge-manifest.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            zip.putNextEntry(new ZipEntry("META-INF/MANIFEST.MF"));
            byte[] million = new byte[1_000_000];
            for (int i = 0; i < 21; i++) {
                zip.write(million);
            }
        }
        assertThrows(IOException.class, () -> JarChecker.check(jar, null));
    }

    static void same(String what, String expected, String actual) {
        assertEquals(expected, actual, what);
    }
}
