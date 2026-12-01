package io.github.robothanzo.discordsync.core.platform;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class CrashReportsTest {

    private static final String REPORT = "---- Minecraft Crash Report ----\n"
        + "// Who set us up the TNT?\n\n"
        + "Time: 12/1/26 8:06 PM\n"
        + "Description: Exception in server tick loop\n\n"
        + "java.lang.NullPointerException: Ticking player\n"
        + "\tat net.minecraft.server.MinecraftServer.tick(SourceFile:1)\n"
        + "\tat net.minecraft.server.MinecraftServer.run(SourceFile:2)\n\n"
        + "A detailed walkthrough of the error, its code path and all known details is as follows:\n";

    @TempDir
    Path dir;

    private Path write(String name, String content, long modifiedMillis) throws IOException {
        Path file = dir.resolve(name);
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
        Files.setLastModifiedTime(file, FileTime.fromMillis(modifiedMillis));
        return file;
    }

    @Test
    void parsesTheDescriptionAndTheExceptionLine() throws IOException {
        Path file = write("crash-2026-12-01_20.06.01-server.txt", REPORT, 5000);

        CrashReportSummary summary = CrashReports.parse(file).get();

        assertThat(summary.fileName()).isEqualTo("crash-2026-12-01_20.06.01-server.txt");
        assertThat(summary.description()).isEqualTo("Exception in server tick loop");
        assertThat(summary.exception()).isEqualTo("java.lang.NullPointerException: Ticking player");
    }

    @Test
    void findsTheNewestReportSinceTheServerStarted() throws IOException {
        write("crash-old.txt", REPORT.replace("Ticking player", "OLD"), 1000);
        write("crash-new.txt", REPORT.replace("Ticking player", "NEW"), 9000);
        write("crash-mid.txt", REPORT.replace("Ticking player", "MID"), 5000);

        Optional<CrashReportSummary> found = CrashReports.findLatest(dir, 4000);

        assertThat(found).isPresent();
        assertThat(found.get().exception()).endsWith("NEW");
    }

    @Test
    void ignoresReportsFromBeforeThisRun() throws IOException {
        write("crash-old.txt", REPORT, 1000);

        assertThat(CrashReports.findLatest(dir, 5000)).isEmpty();
    }

    @Test
    void ignoresFilesThatAreNotCrashReports() throws IOException {
        write("latest.log", REPORT, 9000);
        write("notes.txt", REPORT, 9000);

        assertThat(CrashReports.findLatest(dir, 0)).isEmpty();
    }

    @Test
    void aMissingDirectoryIsNotAnError() {
        assertThat(CrashReports.findLatest(dir.resolve("nope"), 0)).isEmpty();
    }

    @Test
    void aReportWithoutADescriptionStillParses() throws IOException {
        Path file = write("crash-x.txt", "garbage\n", 1);

        CrashReportSummary summary = CrashReports.parse(file).get();

        assertThat(summary.description()).isEmpty();
        assertThat(summary.exception()).isEmpty();
    }
}
