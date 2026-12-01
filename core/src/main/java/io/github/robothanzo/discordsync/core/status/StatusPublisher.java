package io.github.robothanzo.discordsync.core.status;

import io.github.robothanzo.discordsync.core.config.ActivityKind;
import io.github.robothanzo.discordsync.core.config.DiscordSyncConfig;
import io.github.robothanzo.discordsync.core.config.Options;
import io.github.robothanzo.discordsync.core.config.PresenceStatus;
import io.github.robothanzo.discordsync.core.discord.DiscordGateway;
import io.github.robothanzo.discordsync.core.monitor.ServerMonitor;
import io.github.robothanzo.discordsync.core.monitor.ServerState;
import io.github.robothanzo.discordsync.core.platform.Platform;
import io.github.robothanzo.discordsync.core.text.Templates;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Keeps the bot's presence ("Playing 3/20 players online") and optionally a channel topic in sync with the
 * server. Updates are skipped when the text has not changed and throttled to Discord's rate limits (the topic
 * may change only twice per ten minutes, so it has a long minimum interval).
 */
public final class StatusPublisher {

    private final Platform platform;
    private final Supplier<DiscordSyncConfig> config;
    private final DiscordGateway gateway;
    private final ServerMonitor monitor;
    private final Clock clock;

    /** Discord allows two topic edits per ten minutes; forced updates still keep this gap between edits. */
    private static final long MIN_TOPIC_EDIT_GAP_MILLIS = TimeUnit.MINUTES.toMillis(1);

    private long lastPresenceAt;
    private String lastPresence = "";
    private long lastTopicCheckAt;
    private long lastTopicEditAt;
    private String lastTopic = "";

    public StatusPublisher(Platform platform, Supplier<DiscordSyncConfig> config, DiscordGateway gateway,
                           ServerMonitor monitor, Clock clock) {
        this.platform = platform;
        this.config = config;
        this.gateway = gateway;
        this.monitor = monitor;
        this.clock = clock;
    }

    /** Forgets what was last sent, so the next {@link #tick()} publishes again (after a reconnect or reload). */
    public synchronized void reset() {
        lastPresence = "";
        lastTopic = "";
        lastPresenceAt = 0;
        lastTopicCheckAt = 0;
        lastTopicEditAt = 0;
    }

    /** Called every few seconds; publishes whatever is due. */
    public synchronized void tick() {
        if (!gateway.isConnected()) {
            return;
        }
        DiscordSyncConfig cfg = config.get();
        long now = clock.millis();
        if (cfg.get(Options.PRESENCE_ENABLED)
            && now - lastPresenceAt >= TimeUnit.SECONDS.toMillis(cfg.get(Options.PRESENCE_INTERVAL))) {
            publishPresence(cfg, now);
        }
        if (cfg.get(Options.TOPIC_ENABLED)
            && now - lastTopicCheckAt >= TimeUnit.SECONDS.toMillis(cfg.get(Options.TOPIC_INTERVAL))) {
            publishTopic(cfg, now, false);
        }
    }

    /** Publishes right away (server state changed), ignoring the normal intervals. */
    public synchronized void publishNow() {
        if (!gateway.isConnected()) {
            return;
        }
        DiscordSyncConfig cfg = config.get();
        long now = clock.millis();
        if (cfg.get(Options.PRESENCE_ENABLED)) {
            publishPresence(cfg, now);
        }
        if (cfg.get(Options.TOPIC_ENABLED)) {
            publishTopic(cfg, now, true);
        }
    }

    /**
     * Shows the "offline" status as the server shuts down. Returns a future so the caller can wait briefly
     * before the connection is closed.
     */
    public synchronized CompletableFuture<Void> publishOffline() {
        CompletableFuture<Void> topic = CompletableFuture.completedFuture(null);
        if (!gateway.isConnected()) {
            return topic;
        }
        DiscordSyncConfig cfg = config.get();
        if (cfg.get(Options.PRESENCE_ENABLED)) {
            gateway.setPresence(PresenceStatus.DO_NOT_DISTURB, ActivityKind.PLAYING,
                cfg.get(Options.PRESENCE_OFFLINE_TEXT));
        }
        if (cfg.get(Options.TOPIC_ENABLED)) {
            String channel = topicChannel(cfg);
            if (!channel.isEmpty()) {
                topic = gateway.setChannelTopic(channel, cfg.get(Options.TOPIC_OFFLINE_TEXT));
            }
        }
        return topic;
    }

    private void publishPresence(DiscordSyncConfig cfg, long now) {
        lastPresenceAt = now;
        PresenceStatus status;
        String text;
        ServerState state = monitor.state();
        if (state == ServerState.RUNNING) {
            status = cfg.get(Options.PRESENCE_STATUS);
            text = Templates.apply(cfg.get(Options.PRESENCE_TEXT), placeholders());
        } else if (state == ServerState.STOPPED) {
            status = PresenceStatus.DO_NOT_DISTURB;
            text = cfg.get(Options.PRESENCE_OFFLINE_TEXT);
        } else {
            status = PresenceStatus.IDLE;
            text = cfg.get(Options.PRESENCE_OFFLINE_TEXT);
        }
        String key = status + "|" + cfg.get(Options.PRESENCE_ACTIVITY) + "|" + text;
        if (key.equals(lastPresence)) {
            return;
        }
        lastPresence = key;
        gateway.setPresence(status, cfg.get(Options.PRESENCE_ACTIVITY), text);
    }

    private void publishTopic(DiscordSyncConfig cfg, long now, boolean force) {
        String channel = topicChannel(cfg);
        if (channel.isEmpty()) {
            return;
        }
        lastTopicCheckAt = now;
        ServerState state = monitor.state();
        String text = state == ServerState.RUNNING
            ? Templates.apply(cfg.get(Options.TOPIC_TEXT), placeholders())
            : cfg.get(Options.TOPIC_OFFLINE_TEXT);
        if (text.equals(lastTopic)) {
            return; // nothing new to say
        }
        if (force && now - lastTopicEditAt < MIN_TOPIC_EDIT_GAP_MILLIS) {
            return; // the regular interval will pick the change up shortly
        }
        lastTopicEditAt = now;
        lastTopic = text;
        gateway.setChannelTopic(channel, text).exceptionally(error -> {
            platform.logger().warn("Could not update the channel topic (needs Manage Channels): "
                + error.getMessage());
            return null;
        });
    }

    private String topicChannel(DiscordSyncConfig cfg) {
        String channel = cfg.get(Options.TOPIC_CHANNEL);
        return channel.isEmpty() ? cfg.get(Options.CHAT_CHANNEL) : channel;
    }

    private Map<String, String> placeholders() {
        return StatusPlaceholders.of(platform.serverStatus(), TimeUnit.MILLISECONDS.toSeconds(monitor.uptimeMillis()),
            platform.minecraftVersion());
    }
}
