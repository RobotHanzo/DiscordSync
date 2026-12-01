package io.github.robothanzo.discordsync.core.monitor;

import io.github.robothanzo.discordsync.core.config.Options;
import io.github.robothanzo.discordsync.core.platform.CrashReportSummary;
import io.github.robothanzo.discordsync.core.testsupport.FakePlatform;
import io.github.robothanzo.discordsync.core.testsupport.MutableClock;
import io.github.robothanzo.discordsync.core.testsupport.TestConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class ServerMonitorTest {

    /** Records what the monitor reports, as strings. */
    private static final class RecordingSink implements ServerMonitor.Sink {
        final List<String> events = new ArrayList<String>();
        String lastStack = "";
        CrashReportSummary lastCrash;

        @Override
        public void started(long secondsToStart) {
            events.add("started:" + secondsToStart);
        }

        @Override
        public void stopped() {
            events.add("stopped");
        }

        @Override
        public void crashed(CrashReportSummary report) {
            lastCrash = report;
            events.add("crashed");
        }

        @Override
        public void uncleanPreviousShutdown() {
            events.add("unclean");
        }

        @Override
        public void hung(long secondsWithoutTick, String mainThreadStack) {
            lastStack = mainThreadStack;
            events.add("hung:" + secondsWithoutTick);
        }

        @Override
        public void recovered(long secondsFrozen) {
            events.add("recovered:" + secondsFrozen);
        }
    }

    @TempDir
    Path dir;

    private MutableClock clock;
    private TestConfig config;
    private FakePlatform platform;
    private RecordingSink sink;
    private CrashMarker marker;
    private Path markerFile;
    private ServerMonitor monitor;

    @BeforeEach
    void setUp() {
        clock = new MutableClock();
        config = new TestConfig();
        platform = new FakePlatform(dir);
        sink = new RecordingSink();
        markerFile = dir.resolve("data").resolve(".running");
        marker = new CrashMarker(markerFile);
        monitor = new ServerMonitor(platform, config, sink, marker, clock);
    }

    private ServerMonitor freshMonitor() {
        return new ServerMonitor(platform, config, sink, marker, clock);
    }

    // ------------------------------------------------------------------ lifecycle

    @Test
    void aCleanRunReportsStartAndStopAndLeavesNoMarker() {
        monitor.serverStarting();
        assertThat(markerFile).exists();
        clock.advanceSeconds(12);
        monitor.serverStarted();
        clock.advanceSeconds(3600);
        monitor.serverStopping();
        monitor.serverStopped();

        assertThat(sink.events).containsExactly("started:12", "stopped");
        assertThat(markerFile).doesNotExist();
        assertThat(monitor.state()).isEqualTo(ServerState.STOPPED);
    }

    @Test
    void stoppingWithoutAStoppingEventIsACrash() {
        platform.crashReport = Optional.of(new CrashReportSummary("crash-1.txt", "Exception in server tick loop",
            "java.lang.OutOfMemoryError: Java heap space"));
        monitor.serverStarting();
        monitor.serverStarted();

        monitor.serverStopped(); // FML fires "stopped" but never "stopping" when the server loop dies

        assertThat(sink.events).containsExactly("started:0", "crashed");
        assertThat(sink.lastCrash.exception()).contains("OutOfMemoryError");
        assertThat(sink.lastCrash.fileName()).isEqualTo("crash-1.txt");
        assertThat(markerFile).as("already reported, so the next boot must not report it again").doesNotExist();
    }

    @Test
    void aCrashWithoutACrashReportStillGetsAnExplanation() {
        monitor.serverStarting();
        monitor.serverStarted();

        monitor.serverStopped();

        assertThat(sink.lastCrash.description()).isEqualTo("The server stopped unexpectedly.");
    }

    @Test
    void crashingWhileStillStartingIsACrashToo() {
        monitor.serverStarting();

        monitor.serverStopped();

        assertThat(sink.events).containsExactly("crashed");
    }

    @Test
    void crashDetectionCanBeDisabled() {
        config.set(Options.CRASH_DETECTION, false);
        monitor.serverStarting();
        monitor.serverStarted();

        monitor.serverStopped();

        assertThat(sink.events).containsExactly("started:0", "stopped");
        assertThat(markerFile).as("no marker when detection is off").doesNotExist();
    }

    @Test
    void stoppedIsOnlyReportedOnce() {
        monitor.serverStarting();
        monitor.serverStopping();
        monitor.serverStopped();
        monitor.serverStopped();

        assertThat(sink.events).containsExactly("stopped");
    }

    // ------------------------------------------------------------------ run marker (kill -9, power loss)

    @Test
    void aLeftoverMarkerMeansTheLastRunDidNotShutDownCleanly() {
        monitor.serverStarting(); // first run starts ...
        // ... and the process is killed: serverStopped never runs, the marker stays on disk

        ServerMonitor nextBoot = freshMonitor();
        nextBoot.serverStarting();

        assertThat(sink.events).containsExactly("unclean");
        assertThat(markerFile).as("and the new run re-creates it").exists();
    }

    @Test
    void aCleanShutdownLeavesNothingForTheNextBootToReport() {
        monitor.serverStarting();
        monitor.serverStopping();
        monitor.serverStopped();
        sink.events.clear();

        freshMonitor().serverStarting();

        assertThat(sink.events).isEmpty();
    }

    @Test
    void theMarkerIsNotCheckedWhenCrashDetectionIsOff() throws Exception {
        Files.createDirectories(markerFile.getParent());
        Files.write(markerFile, "started=1\n".getBytes());
        config.set(Options.CRASH_DETECTION, false);

        monitor.serverStarting();

        assertThat(sink.events).isEmpty();
    }

    @Test
    void anExternalShutdownLikeCtrlCIsAStopNotACrash() {
        monitor.serverStarting();
        monitor.serverStarted();

        monitor.jvmExiting();
        monitor.serverStopped(); // a late event after the hook must not double report

        assertThat(sink.events).containsExactly("started:0", "stopped");
        assertThat(markerFile).doesNotExist();
    }

    // ------------------------------------------------------------------ watchdog

    private void runningServer() {
        monitor.serverStarting();
        monitor.serverStarted();
        sink.events.clear();
        monitor.heartbeat();
    }

    @Test
    void aFreezeIsReportedOnceAfterTheThreshold() {
        runningServer();

        clock.advanceSeconds(59);
        monitor.checkWatchdog();
        assertThat(sink.events).isEmpty();

        clock.advanceSeconds(1);
        monitor.checkWatchdog();
        monitor.checkWatchdog();
        clock.advanceSeconds(30);
        monitor.checkWatchdog();

        assertThat(sink.events).as("one alert, not one per check").containsExactly("hung:60");
    }

    @Test
    void recoveryIsReportedWithTheTotalFreezeDuration() {
        runningServer();
        clock.advanceSeconds(75);
        monitor.checkWatchdog();

        monitor.heartbeat();

        assertThat(sink.events).containsExactly("hung:75", "recovered:75");
    }

    @Test
    void aFreezeCanBeReportedAgainAfterRecovering() {
        runningServer();
        clock.advanceSeconds(61);
        monitor.checkWatchdog();
        monitor.heartbeat();
        clock.advanceSeconds(120);
        monitor.checkWatchdog();

        assertThat(sink.events).containsExactly("hung:61", "recovered:61", "hung:120");
    }

    @Test
    void normalTickingNeverAlerts() {
        runningServer();

        for (int i = 0; i < 100; i++) {
            clock.advanceSeconds(1);
            monitor.heartbeat();
            monitor.checkWatchdog();
        }

        assertThat(sink.events).isEmpty();
    }

    @Test
    void theWatchdogStaysQuietWhileTheServerIsStillLoading() {
        monitor.serverStarting(); // loading worlds can take minutes without any tick
        clock.advanceSeconds(600);

        monitor.checkWatchdog();

        assertThat(sink.events).isEmpty();
    }

    @Test
    void theWatchdogStaysQuietBeforeTheFirstTick() {
        monitor.serverStarting();
        monitor.serverStarted();
        sink.events.clear();
        clock.advanceSeconds(600);

        monitor.checkWatchdog();

        assertThat(sink.events).isEmpty();
    }

    @Test
    void theWatchdogStaysQuietDuringAGracefulShutdown() {
        runningServer();
        monitor.serverStopping();
        clock.advanceSeconds(600);

        monitor.checkWatchdog();

        assertThat(sink.events).isEmpty();
    }

    @Test
    void theThresholdAndTheSwitchComeFromTheConfiguration() {
        config.set(Options.STALL_SECONDS, 10);
        runningServer();

        clock.advanceSeconds(10);
        monitor.checkWatchdog();
        assertThat(sink.events).containsExactly("hung:10");

        sink.events.clear();
        monitor.heartbeat();
        sink.events.clear();
        config.set(Options.WATCHDOG, false);
        clock.advanceSeconds(500);
        monitor.checkWatchdog();
        assertThat(sink.events).isEmpty();
    }

    @Test
    void theFreezeAlertCarriesTheMainThreadsStackWhenEnabled() {
        runningServer(); // the test thread plays the server thread
        clock.advanceSeconds(60);

        monitor.checkWatchdog();

        assertThat(sink.lastStack).contains("at ").contains(getClass().getName());
    }

    @Test
    void theStackCanBeLeftOut() {
        config.set(Options.INCLUDE_STACK, false);
        runningServer();
        clock.advanceSeconds(60);

        monitor.checkWatchdog();

        assertThat(sink.lastStack).isEmpty();
    }

    @Test
    void uptimeIsMeasuredFromWhenLoadingBegan() {
        assertThat(monitor.uptimeMillis()).isZero();
        monitor.serverStarting();
        clock.advanceSeconds(90);

        assertThat(monitor.uptimeMillis()).isEqualTo(90_000);
    }
}
