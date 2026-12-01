package io.github.robothanzo.discordsync.core.monitor;

import io.github.robothanzo.discordsync.core.config.DiscordSyncConfig;
import io.github.robothanzo.discordsync.core.config.Options;
import io.github.robothanzo.discordsync.core.platform.CrashReportSummary;
import io.github.robothanzo.discordsync.core.platform.Platform;

import java.time.Clock;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Detects crashes and freezes. Three independent signals are combined because no single one covers every failure:
 * <ol>
 *   <li><b>Stop without a stopping event</b> - the platform reports "stopped" although no graceful shutdown began:
 *       an in-game crash (the server loop died with an exception).</li>
 *   <li><b>Tick watchdog</b> - the main thread stopped ticking (deadlock, endless loop, huge GC pause).</li>
 *   <li><b>Leftover run marker</b> - the previous run never cleaned up after itself: the process was killed or the
 *       machine lost power, so nothing could be reported at the time. Reported on the next start.</li>
 * </ol>
 */
public final class ServerMonitor {

    /** Receives what the monitor detects. Implemented by the Discord announcer. */
    public interface Sink {
        void started(long secondsToStart);

        /** The server finished a graceful shutdown. */
        void stopped();

        void crashed(CrashReportSummary report);

        /** The previous run did not shut down cleanly. */
        void uncleanPreviousShutdown();

        void hung(long secondsWithoutTick, String mainThreadStack);

        void recovered(long secondsFrozen);
    }

    private static final int STACK_FRAMES = 12;

    private final Platform platform;
    private final Supplier<DiscordSyncConfig> config;
    private final Sink sink;
    private final CrashMarker marker;
    private final Clock clock;

    private volatile ServerState state = ServerState.STARTING;
    private volatile boolean stopRequested;
    private volatile long startingAtMillis;
    private volatile long lastTickMillis;
    private volatile Thread serverThread;
    private volatile long hangReportedAtMillis;

    public ServerMonitor(Platform platform, Supplier<DiscordSyncConfig> config, Sink sink, CrashMarker marker,
                         Clock clock) {
        this.platform = platform;
        this.config = config;
        this.sink = sink;
        this.marker = marker;
        this.clock = clock;
    }

    public ServerState state() {
        return state;
    }

    /** Milliseconds since the server started loading, or 0 before that. */
    public long uptimeMillis() {
        long start = startingAtMillis;
        return start == 0 ? 0 : Math.max(0, clock.millis() - start);
    }

    // ------------------------------------------------------------------ lifecycle events

    public void serverStarting() {
        startingAtMillis = clock.millis();
        state = ServerState.STARTING;
        stopRequested = false;
        lastTickMillis = 0;
        hangReportedAtMillis = 0;
        if (config.get().get(Options.CRASH_DETECTION)) {
            if (marker.existed()) {
                sink.uncleanPreviousShutdown();
            }
            marker.create(startingAtMillis);
        }
    }

    public void serverStarted() {
        state = ServerState.RUNNING;
        sink.started(TimeUnit.MILLISECONDS.toSeconds(uptimeMillis()));
    }

    /** A graceful shutdown has begun. */
    public void serverStopping() {
        stopRequested = true;
        state = ServerState.STOPPING;
    }

    /** The server has stopped. A stop that was never announced by {@link #serverStopping()} is a crash. */
    public void serverStopped() {
        if (state == ServerState.STOPPED) {
            return;
        }
        boolean crashed = !stopRequested && config.get().get(Options.CRASH_DETECTION);
        state = ServerState.STOPPED;
        if (crashed) {
            Optional<CrashReportSummary> report = platform.findCrashReport(startingAtMillis);
            sink.crashed(report.orElse(new CrashReportSummary("", "The server stopped unexpectedly.", "")));
        } else {
            sink.stopped();
        }
        marker.clear();
    }

    /**
     * The JVM is exiting (Ctrl+C, SIGTERM, {@code System.exit}) without the platform reporting a stop. That is an
     * external shutdown rather than a crash, so it is announced as a normal stop.
     */
    public void jvmExiting() {
        if (state == ServerState.STOPPED) {
            return;
        }
        state = ServerState.STOPPED;
        sink.stopped();
        marker.clear();
    }

    // ------------------------------------------------------------------ watchdog

    /** Called on every server tick (from the main thread). Must stay cheap. */
    public void heartbeat() {
        long now = clock.millis();
        long previousTick = lastTickMillis;
        lastTickMillis = now;
        if (serverThread == null) {
            serverThread = Thread.currentThread();
        }
        if (hangReportedAtMillis != 0) {
            hangReportedAtMillis = 0;
            // The freeze lasted from the last tick before it until this one.
            sink.recovered(TimeUnit.MILLISECONDS.toSeconds(now - previousTick));
        }
    }

    /** Checks for a frozen main thread. Invoked periodically from a background thread. */
    public void checkWatchdog() {
        DiscordSyncConfig cfg = config.get();
        long lastTick = lastTickMillis;
        if (!cfg.get(Options.WATCHDOG) || state != ServerState.RUNNING || lastTick == 0 || hangReportedAtMillis != 0) {
            return;
        }
        long now = clock.millis();
        long stalledSeconds = TimeUnit.MILLISECONDS.toSeconds(now - lastTick);
        if (stalledSeconds >= cfg.get(Options.STALL_SECONDS)) {
            hangReportedAtMillis = now;
            String stack = cfg.get(Options.INCLUDE_STACK) ? describeStack(serverThread) : "";
            sink.hung(stalledSeconds, stack);
        }
    }

    static String describeStack(Thread thread) {
        if (thread == null) {
            return "";
        }
        StackTraceElement[] frames = thread.getStackTrace();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < frames.length && i < STACK_FRAMES; i++) {
            sb.append("at ").append(frames[i]).append('\n');
        }
        if (frames.length > STACK_FRAMES) {
            sb.append("... ").append(frames.length - STACK_FRAMES).append(" more");
        }
        return sb.toString().trim();
    }
}
