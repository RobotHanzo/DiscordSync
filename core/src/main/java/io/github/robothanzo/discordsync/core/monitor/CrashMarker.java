package io.github.robothanzo.discordsync.core.monitor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A file that exists exactly while the server is running. If it is still there on the next start, the previous
 * run ended without a clean shutdown - a crash, a {@code kill -9}, an out-of-memory kill or a power cut. This is
 * the one signal that survives failures where the JVM never gets a chance to report anything.
 */
public final class CrashMarker {

    private final Path file;

    public CrashMarker(Path file) {
        this.file = file;
    }

    /** True when a previous run left the marker behind. */
    public boolean existed() {
        return Files.exists(file);
    }

    /** Records that the server is now running. */
    public void create(long startedAtMillis) {
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Files.write(file, ("started=" + startedAtMillis + "\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
            // Crash detection on the next boot is best effort; never break the server over it.
        }
    }

    /** Records that the server shut down (cleanly, or the crash was already reported). */
    public void clear() {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // best effort
        }
    }
}
