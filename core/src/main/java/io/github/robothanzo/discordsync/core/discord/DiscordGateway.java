package io.github.robothanzo.discordsync.core.discord;

import io.github.robothanzo.discordsync.core.config.ActivityKind;
import io.github.robothanzo.discordsync.core.config.PresenceStatus;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * The only door between DiscordSync's logic and a Discord library. The production implementation wraps JDA;
 * tests use mocks so the bridge can be verified without a network or a bot token.
 */
public interface DiscordGateway {

    /** Receives everything that happens on Discord. Callbacks may arrive on any thread. */
    interface Listener {
        void onReady();

        void onMessage(DiscordMessage message);

        void onCommand(SlashInvocation invocation);

        /** The connection was lost; the library reconnects on its own. */
        void onDisconnected(String reason);
    }

    /** Connects and blocks until the bot is ready; throws with a user-friendly message on failure. */
    void connect(String token, String guildId, boolean wantMessageContent, Listener listener) throws DiscordException;

    /** Disconnects, waiting up to the timeout for pending requests to flush. */
    void shutdown(long timeoutMillis);

    boolean isConnected();

    /** Gateway latency in milliseconds, or -1 when unknown. */
    long pingMillis();

    /** The bot's own account name, for diagnostics; empty when not connected. */
    String botName();

    CompletableFuture<Void> sendMessage(String channelId, OutgoingMessage message);

    /**
     * Finds a webhook with the given name in the channel and returns its URL, creating one when {@code create}
     * is set and none exists.
     */
    CompletableFuture<Optional<String>> resolveWebhook(String channelId, String name, boolean create);

    void setPresence(PresenceStatus status, ActivityKind kind, String text);

    CompletableFuture<Void> setChannelTopic(String channelId, String topic);

    /** Replaces the bot's slash commands (guild scoped when {@code guildId} is not empty). */
    CompletableFuture<Void> registerCommands(String guildId, List<SlashCommandSpec> commands);

    /** The ids of the roles a guild member holds. Fails when the user is not in the guild. */
    CompletableFuture<Set<String>> memberRoleIds(String guildId, String userId);

    CompletableFuture<Void> addRole(String guildId, String userId, String roleId);

    CompletableFuture<Void> removeRole(String guildId, String userId, String roleId);
}
