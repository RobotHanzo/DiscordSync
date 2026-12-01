package dev.robothanzo.discordsync.core.testsupport;

import dev.robothanzo.discordsync.core.DiscordSyncCore;
import dev.robothanzo.discordsync.core.config.Options;
import dev.robothanzo.discordsync.core.discord.DiscordException;
import dev.robothanzo.discordsync.core.discord.DiscordGateway;
import dev.robothanzo.discordsync.core.discord.OutgoingMessage;
import dev.robothanzo.discordsync.core.discord.SlashCommandSpec;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A real {@link DiscordSyncCore} on a fake platform and a scripted Discord gateway.
 *
 * <p>The gateway behaves like the real one: {@code connect} succeeds (or fails on demand) and then fires
 * {@code onReady}, and everything the core sends is recorded for assertions.
 */
public final class CoreFixture implements AutoCloseable {

    /** A scripted {@link DiscordGateway}. */
    public static final class ScriptedGateway implements DiscordGateway {
        public final AtomicBoolean connected = new AtomicBoolean();
        public final AtomicInteger connectCalls = new AtomicInteger();
        public final AtomicInteger shutdownCalls = new AtomicInteger();
        public final AtomicReference<Listener> listener = new AtomicReference<Listener>();
        public final AtomicReference<String> lastToken = new AtomicReference<String>();
        public final AtomicReference<String> lastGuild = new AtomicReference<String>();
        public final List<String> sentChannels = new CopyOnWriteArrayList<String>();
        public final List<OutgoingMessage> sent = new CopyOnWriteArrayList<OutgoingMessage>();
        public final List<List<SlashCommandSpec>> registered = new CopyOnWriteArrayList<List<SlashCommandSpec>>();
        public final List<String> presences = new CopyOnWriteArrayList<String>();
        public final List<String> topics = new CopyOnWriteArrayList<String>();
        public final List<String> roleChanges = new CopyOnWriteArrayList<String>();
        public volatile DiscordException connectFailure;
        public volatile Optional<String> webhookToReturn = Optional.empty();
        public volatile Set<String> rolesToReturn = Collections.emptySet();

        @Override
        public void connect(String token, String guildId, boolean wantMessageContent, Listener l) throws DiscordException {
            connectCalls.incrementAndGet();
            lastToken.set(token);
            lastGuild.set(guildId);
            if (connectFailure != null) {
                throw connectFailure;
            }
            listener.set(l);
            connected.set(true);
            l.onReady();
        }

        @Override
        public void shutdown(long timeoutMillis) {
            shutdownCalls.incrementAndGet();
            connected.set(false);
        }

        @Override
        public boolean isConnected() {
            return connected.get();
        }

        @Override
        public long pingMillis() {
            return connected.get() ? 42 : -1;
        }

        @Override
        public String botName() {
            return connected.get() ? "TestBot" : "";
        }

        @Override
        public CompletableFuture<Void> sendMessage(String channelId, OutgoingMessage message) {
            sentChannels.add(channelId);
            sent.add(message);
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletableFuture<Optional<String>> resolveWebhook(String channelId, String name, boolean create) {
            return CompletableFuture.completedFuture(webhookToReturn);
        }

        @Override
        public void setPresence(dev.robothanzo.discordsync.core.config.PresenceStatus status,
                                dev.robothanzo.discordsync.core.config.ActivityKind kind, String text) {
            presences.add(status + "|" + kind + "|" + text);
        }

        @Override
        public CompletableFuture<Void> setChannelTopic(String channelId, String topic) {
            topics.add(channelId + "|" + topic);
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletableFuture<Void> registerCommands(String guildId, List<SlashCommandSpec> commands) {
            registered.add(new ArrayList<SlashCommandSpec>(commands));
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletableFuture<Set<String>> memberRoleIds(String guildId, String userId) {
            return CompletableFuture.completedFuture(rolesToReturn);
        }

        @Override
        public CompletableFuture<Void> addRole(String guildId, String userId, String roleId) {
            roleChanges.add("add:" + userId + ":" + roleId);
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletableFuture<Void> removeRole(String guildId, String userId, String roleId) {
            roleChanges.add("remove:" + userId + ":" + roleId);
            return CompletableFuture.completedFuture(null);
        }

        /** The plain text of every message sent to Discord, in order. */
        public List<String> sentTexts() {
            List<String> out = new ArrayList<String>();
            for (OutgoingMessage message : sent) {
                out.add(message.embed() != null ? message.embed().description() : message.content());
            }
            return out;
        }

        public void waitForConnects(int count) throws InterruptedException {
            long deadline = System.currentTimeMillis() + 5000;
            while (connectCalls.get() < count && System.currentTimeMillis() < deadline) {
                Thread.sleep(10);
            }
        }
    }

    public final FakePlatform platform;
    public final ScriptedGateway gateway = new ScriptedGateway();
    public final FakeHttp http = new FakeHttp();
    public final MutableClock clock = new MutableClock();
    public final Map<String, String> env = new HashMap<String, String>();
    public final DiscordSyncCore core;

    private CoreFixture(Path dir, Map<String, String> environment) {
        env.putAll(environment);
        platform = new FakePlatform(dir.resolve("data"));
        core = new DiscordSyncCore(platform, "1.2.3", gateway, http, clock, env);
    }

    /** A core with no token configured (so it stays disconnected until told otherwise). */
    public static CoreFixture create(Path dir) {
        return new CoreFixture(dir, Collections.<String, String>emptyMap());
    }

    /** A core with a token and a chat channel configured, ready to connect on {@link #core}.enable(). */
    public static CoreFixture createConfigured(Path dir) {
        Map<String, String> env = new HashMap<String, String>();
        env.put("DISCORDSYNC_TOKEN", "test-token");
        return new CoreFixture(dir, env);
    }

    /** Enables the core and waits for the (background) connection attempt. */
    public CoreFixture enableAndConnect() throws Exception {
        core.enable();
        if (!env.isEmpty()) {
            gateway.waitForConnects(1);
        }
        return this;
    }

    public CoreFixture chatChannel(String channelId) {
        try {
            core.configManager().set(Options.CHAT_CHANNEL, channelId);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return this;
    }

    @Override
    public void close() {
        core.disable();
    }
}
