package io.github.robothanzo.discordsync.core.platform;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Reads Minecraft crash reports ({@code crash-reports/crash-*.txt}). The format has been stable across every
 * version, so platform adapters can use this to implement {@link Platform#findCrashReport(long)}.
 */
public final class CrashReports {

    private CrashReports() {
    }

    /** The newest report in the directory modified at or after {@code sinceEpochMillis}. */
    public static Optional<CrashReportSummary> findLatest(Path directory, long sinceEpochMillis) {
        if (!Files.isDirectory(directory)) {
            return Optional.empty();
        }
        Path newest = null;
        long newestTime = Long.MIN_VALUE;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory, "crash-*.txt")) {
            for (Path path : stream) {
                long modified = Files.getLastModifiedTime(path).toMillis();
                if (modified >= sinceEpochMillis && modified > newestTime) {
                    newest = path;
                    newestTime = modified;
                }
            }
        } catch (IOException e) {
            return Optional.empty();
        }
        return newest == null ? Optional.<CrashReportSummary>empty() : parse(newest);
    }

    /** Extracts the description and exception line of one crash report. */
    public static Optional<CrashReportSummary> parse(Path file) {
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return Optional.empty();
        }
        String description = "";
        String exception = "";
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.startsWith("Description:")) {
                description = line.substring("Description:".length()).trim();
                for (int j = i + 1; j < lines.size(); j++) {
                    String candidate = lines.get(j).trim();
                    if (!candidate.isEmpty() && !candidate.startsWith("at ")) {
                        exception = candidate;
                        break;
                    }
                }
                break;
            }
        }
        return Optional.of(new CrashReportSummary(file.getFileName().toString(), description, exception));
    }
}
