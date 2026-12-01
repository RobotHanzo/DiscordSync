package io.github.robothanzo.discordsync.core.status;

import io.github.robothanzo.discordsync.core.config.ActivityKind;
import io.github.robothanzo.discordsync.core.config.Options;
import io.github.robothanzo.discordsync.core.config.PresenceStatus;
import io.github.robothanzo.discordsync.core.discord.DiscordGateway;
import io.github.robothanzo.discordsync.core.monitor.CrashMarker;
import io.github.robothanzo.discordsync.core.monitor.ServerMonitor;
import io.github.robothanzo.discordsync.core.platform.CrashReportSummary;
import io.github.robothanzo.discordsync.core.platform.ServerStatus;
import io.github.robothanzo.discordsync.core.testsupport.FakePlatform;
import io.github.robothanzo.discordsync.core.testsupport.MutableClock;
import io.github.robothanzo.discordsync.core.testsupport.TestConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StatusPublisherTest {

    private static final String CHANNEL = "555555555555555555";

    @TempDir
    Path dir;

    private MutableClock clock;
    private TestConfig config;
    private FakePlatform platform;
    private DiscordGateway gateway;
    private ServerMonitor monitor;
    private StatusPublisher publisher;

    @BeforeEach
    void setUp() {
        clock = new MutableClock();
        config = new TestConfig();
        platform = new FakePlatform(dir);
        gateway = mock(DiscordGateway.class);
        when(gateway.isConnected()).thenReturn(true);
        when(gateway.setChannelTopic(anyString(), anyString())).thenReturn(CompletableFuture.<Void>completedFuture(null));
        monitor = new ServerMonitor(platform, config, new NoopSink(), new CrashMarker(dir.resolve(".running")), clock);
        monitor.serverStarting();
        monitor.serverStarted();
        publisher = new StatusPublisher(platform, config, gateway, monitor, clock);
        platform.status = new ServerStatus(3, 20, Arrays.asList("Steve", "Alex", "Notch"), 19.84, 41.2, "§aMy server");
        config.set(Options.CHAT_CHANNEL, CHANNEL);
    }

    private static final class NoopSink implements ServerMonitor.Sink {
        @Override
        public void started(long secondsToStart) {
        }

        @Override
        public void stopped() {
        }

        @Override
        public void crashed(CrashReportSummary report) {
        }

        @Override
        public void uncleanPreviousShutdown() {
        }

        @Override
        public void hung(long secondsWithoutTick, String mainThreadStack) {
        }

        @Override
        public void recovered(long secondsFrozen) {
        }
    }

    // ------------------------------------------------------------------ presence

    @Test
    void showsPlayerCountInTheBotsStatus() {
        publisher.tick();

        verify(gateway).setPresence(PresenceStatus.ONLINE, ActivityKind.PLAYING, "3/20 players online");
    }

    @Test
    void presenceTextUsesAllPlaceholders() {
        config.set(Options.PRESENCE_TEXT, "{online}/{max} | TPS {tps} | {mspt}ms | up {uptime} | {players} | {version} | {motd}");
        clock.advanceSeconds(3725);

        publisher.tick();

        verify(gateway).setPresence(PresenceStatus.ONLINE, ActivityKind.PLAYING,
            "3/20 | TPS 19.8 | 41.2ms | up 1h 2m | Steve, Alex, Notch | 1.0 | My server");
    }

    @Test
    void doesNotResendUnchangedPresence() {
        publisher.tick();
        clock.advanceSeconds(31);
        publisher.tick();
        clock.advanceSeconds(31);
        publisher.tick();

        verify(gateway, times(1)).setPresence(any(PresenceStatus.class), any(ActivityKind.class), anyString());
    }

    @Test
    void resendsWhenThePlayerCountChanges() {
        publisher.tick();
        platform.status = new ServerStatus(4, 20, Arrays.asList("A", "B", "C", "D"), 20.0, 10.0, "");
        clock.advanceSeconds(31);

        publisher.tick();

        verify(gateway).setPresence(PresenceStatus.ONLINE, ActivityKind.PLAYING, "4/20 players online");
    }

    @Test
    void respectsTheConfiguredInterval() {
        publisher.tick();
        platform.status = new ServerStatus(9, 20, Arrays.asList("A"), 20.0, 10.0, "");
        clock.advanceSeconds(20); // still inside the 30s interval

        publisher.tick();

        verify(gateway, times(1)).setPresence(any(PresenceStatus.class), any(ActivityKind.class), anyString());
    }

    @Test
    void usesTheConfiguredStatusAndActivity() {
        config.set(Options.PRESENCE_STATUS, PresenceStatus.DO_NOT_DISTURB);
        config.set(Options.PRESENCE_ACTIVITY, ActivityKind.WATCHING);

        publisher.tick();

        verify(gateway).setPresence(PresenceStatus.DO_NOT_DISTURB, ActivityKind.WATCHING, "3/20 players online");
    }

    @Test
    void presenceCanBeDisabled() {
        config.set(Options.PRESENCE_ENABLED, false);

        publisher.tick();

        verify(gateway, never()).setPresence(any(PresenceStatus.class), any(ActivityKind.class), anyString());
    }

    @Test
    void doesNothingWhileDisconnected() {
        when(gateway.isConnected()).thenReturn(false);

        publisher.tick();
        publisher.publishNow();

        verify(gateway, never()).setPresence(any(PresenceStatus.class), any(ActivityKind.class), anyString());
        verify(gateway, never()).setChannelTopic(anyString(), anyString());
    }

    @Test
    void showsAnIdleOfflineStatusWhileTheServerIsStarting() {
        ServerMonitor starting = new ServerMonitor(platform, config, new NoopSink(),
            new CrashMarker(dir.resolve(".other")), clock);
        starting.serverStarting();
        publisher = new StatusPublisher(platform, config, gateway, starting, clock);

        publisher.tick();

        verify(gateway).setPresence(PresenceStatus.IDLE, ActivityKind.PLAYING, "Server offline");
    }

    @Test
    void publishOfflineShowsDoNotDisturbAndTheOfflineTopic() {
        config.set(Options.TOPIC_ENABLED, true);

        publisher.publishOffline();

        verify(gateway).setPresence(PresenceStatus.DO_NOT_DISTURB, ActivityKind.PLAYING, "Server offline");
        verify(gateway).setChannelTopic(CHANNEL, "🔴 Server offline");
    }

    @Test
    void resetMakesTheNextTickRepublishEvenIfUnchanged() {
        publisher.tick();
        publisher.reset();

        publisher.tick();

        verify(gateway, times(2)).setPresence(PresenceStatus.ONLINE, ActivityKind.PLAYING, "3/20 players online");
    }

    // ------------------------------------------------------------------ topic

    @Test
    void topicIsOffByDefault() {
        publisher.tick();

        verify(gateway, never()).setChannelTopic(anyString(), anyString());
    }

    @Test
    void updatesTheChatChannelTopicWhenEnabled() {
        config.set(Options.TOPIC_ENABLED, true);

        publisher.tick();

        verify(gateway).setChannelTopic(CHANNEL, "🟢 3/20 online · TPS 19.8 · up 0s");
    }

    @Test
    void aSeparateTopicChannelCanBeConfigured() {
        config.set(Options.TOPIC_ENABLED, true);
        config.set(Options.TOPIC_CHANNEL, "666666666666666666");

        publisher.tick();

        verify(gateway).setChannelTopic(eq("666666666666666666"), anyString());
    }

    @Test
    void topicEditsAreRateLimitedToTheConfiguredInterval() {
        config.set(Options.TOPIC_ENABLED, true);
        publisher.tick();
        platform.status = new ServerStatus(7, 20, Arrays.asList("A"), 20.0, 10.0, "");

        clock.advanceSeconds(300); // inside the 600s interval
        publisher.tick();
        verify(gateway, times(1)).setChannelTopic(anyString(), anyString());

        clock.advanceSeconds(301);
        publisher.tick();
        ArgumentCaptor<String> topic = ArgumentCaptor.forClass(String.class);
        verify(gateway, times(2)).setChannelTopic(eq(CHANNEL), topic.capture());
        assertThat(topic.getValue()).contains("7/20");
    }

    @Test
    void unchangedTopicIsNeverResent() {
        config.set(Options.TOPIC_ENABLED, true);
        config.set(Options.TOPIC_TEXT, "static text");
        publisher.tick();
        clock.advanceSeconds(700);
        publisher.tick();
        clock.advanceSeconds(700);
        publisher.tick();

        verify(gateway, times(1)).setChannelTopic(CHANNEL, "static text");
    }

    @Test
    void forcedUpdatesStillKeepAMinuteBetweenTopicEdits() {
        config.set(Options.TOPIC_ENABLED, true);
        publisher.publishNow();
        platform.status = new ServerStatus(8, 20, Arrays.asList("A"), 20.0, 10.0, "");

        clock.advanceSeconds(10);
        publisher.publishNow(); // too soon after the previous edit
        verify(gateway, times(1)).setChannelTopic(anyString(), anyString());

        clock.advanceSeconds(61);
        publisher.publishNow();
        verify(gateway, times(2)).setChannelTopic(anyString(), anyString());
    }

    @Test
    void aFailingTopicEditDoesNotBreakTheLoop() {
        config.set(Options.TOPIC_ENABLED, true);
        CompletableFuture<Void> failed = new CompletableFuture<Void>();
        failed.completeExceptionally(new RuntimeException("Missing Permissions"));
        when(gateway.setChannelTopic(anyString(), anyString())).thenReturn(failed);

        publisher.tick();

        assertThat(platform.log.warnings).anyMatch(w -> w.contains("channel topic") && w.contains("Missing Permissions"));
    }

    @Test
    void noTopicChannelMeansNoTopicEdit() {
        config.set(Options.CHAT_CHANNEL, "");
        config.set(Options.TOPIC_ENABLED, true);

        publisher.tick();

        verify(gateway, never()).setChannelTopic(anyString(), anyString());
    }
}
