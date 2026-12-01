package io.github.robothanzo.discordsync.core.bridge;

import io.github.robothanzo.discordsync.core.config.DiscordSyncConfig;
import io.github.robothanzo.discordsync.core.config.EventStyle;
import io.github.robothanzo.discordsync.core.config.EventType;
import io.github.robothanzo.discordsync.core.config.Options;
import io.github.robothanzo.discordsync.core.discord.DiscordGateway;
import io.github.robothanzo.discordsync.core.discord.OutgoingMessage;
import io.github.robothanzo.discordsync.core.platform.PlatformLogger;
import io.github.robothanzo.discordsync.core.text.Templates;
import io.github.robothanzo.discordsync.core.text.TextUtil;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** Posts server and player events (joins, deaths, crashes, ...) to Discord using the configured templates. */
public final class EventAnnouncer {

    private final Supplier<DiscordSyncConfig> config;
    private final DiscordGateway gateway;
    private final PlatformLogger logger;

    public EventAnnouncer(Supplier<DiscordSyncConfig> config, DiscordGateway gateway, PlatformLogger logger) {
        this.config = config;
        this.gateway = gateway;
        this.logger = logger;
    }

    /**
     * Announces an event. Does nothing when the event is disabled, no channel is configured or Discord is not
     * connected. The returned future lets callers that are about to shut down wait for delivery.
     */
    public CompletableFuture<Void> announce(EventType type, Map<String, String> values) {
        return announce(type, values, "");
    }

    /** Like {@link #announce(EventType, Map)} with a block of monospace detail (a stack trace, say) appended. */
    public CompletableFuture<Void> announce(EventType type, Map<String, String> values, String codeBlock) {
        DiscordSyncConfig cfg = config.get();
        String channel = cfg.get(Options.EVENTS_CHANNEL);
        if (channel.isEmpty()) {
            channel = cfg.get(Options.CHAT_CHANNEL);
        }
        if (!cfg.eventEnabled(type) || channel.isEmpty() || !gateway.isConnected()) {
            return CompletableFuture.completedFuture(null);
        }
        Map<String, String> clean = new HashMap<String, String>();
        for (Map.Entry<String, String> entry : values.entrySet()) {
            clean.put(entry.getKey(), TextUtil.stripFormatting(entry.getValue()));
        }
        String text = Templates.apply(cfg.eventMessage(type), clean).trim();
        if (text.isEmpty()) {
            return CompletableFuture.completedFuture(null);
        }
        if (!codeBlock.isEmpty()) {
            // Keep room for the message itself within Discord's 2000 character limit.
            text = text + "\n```\n" + TextUtil.truncate(codeBlock.replace("```", "'''"), 1500) + "\n```";
        }
        OutgoingMessage message = cfg.get(Options.EVENT_STYLE) == EventStyle.EMBED
            ? OutgoingMessage.embed(new OutgoingMessage.Embed("", text, type.color()))
            : OutgoingMessage.text(text);
        final EventType eventType = type;
        return gateway.sendMessage(channel, message).whenComplete((ok, error) -> {
            if (error != null) {
                logger.warn("Could not announce " + eventType.key() + " in Discord: " + ChatBridge.rootMessage(error));
            }
        });
    }

    /** Convenience for events with a single player placeholder. */
    public CompletableFuture<Void> announcePlayer(EventType type, String player) {
        Map<String, String> values = new HashMap<String, String>();
        values.put("player", player);
        return announce(type, values);
    }
}
