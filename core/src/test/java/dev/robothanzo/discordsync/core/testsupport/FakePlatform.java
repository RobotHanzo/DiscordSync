package dev.robothanzo.discordsync.core.testsupport;

import dev.robothanzo.discordsync.core.assets.AssetSource;
import dev.robothanzo.discordsync.core.platform.CrashReportSummary;
import dev.robothanzo.discordsync.core.platform.ItemSupport;
import dev.robothanzo.discordsync.core.platform.MapSupport;
import dev.robothanzo.discordsync.core.platform.Platform;
import dev.robothanzo.discordsync.core.platform.PlatformLogger;
import dev.robothanzo.discordsync.core.platform.PlatformPlayer;
import dev.robothanzo.discordsync.core.platform.ServerStatus;
import dev.robothanzo.discordsync.core.text.McText;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;

/** An in-memory {@link Platform}: server-thread tasks run immediately and everything sent is recorded. */
public final class FakePlatform implements Platform {

    public final Path dataDir;
    public final RecordingLogger log = new RecordingLogger();
    public final List<McText> broadcasts = new CopyOnWriteArrayList<McText>();
    public final Map<UUID, FakePlayer> players = new ConcurrentHashMap<UUID, FakePlayer>();
    public final List<String> consoleCommands = new CopyOnWriteArrayList<String>();

    public volatile ServerStatus status = new ServerStatus(0, 20, Collections.<String>emptyList(), 20.0, 12.0, "A Minecraft Server");
    public volatile boolean onlineMode = true;
    public volatile Optional<CrashReportSummary> crashReport = Optional.empty();
    public volatile List<String> consoleOutput = Arrays.asList("There are 0/20 players online:");
    /** Capabilities a test switches on; none by default, like a platform that cannot do them. */
    public volatile MapSupport maps;
    public volatile ItemSupport items;
    public volatile AssetSource mods;

    public FakePlatform(Path dataDir) {
        this.dataDir = dataDir;
    }

    public FakePlayer addPlayer(String name) {
        FakePlayer player = new FakePlayer(name, UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes()));
        players.put(player.uuid(), player);
        return player;
    }

    public FakePlayer addPlayer(String name, UUID uuid) {
        FakePlayer player = new FakePlayer(name, uuid);
        players.put(uuid, player);
        return player;
    }

    @Override
    public String platformName() {
        return "Fake 1.0";
    }

    @Override
    public String minecraftVersion() {
        return "1.0";
    }

    @Override
    public PlatformLogger logger() {
        return log;
    }

    @Override
    public Path dataDirectory() {
        return dataDir;
    }

    @Override
    public boolean isOnlineMode() {
        return onlineMode;
    }

    /** When set, server-thread tasks wait in {@link #deferred} until a test runs them. */
    public volatile boolean deferServerThread;
    public final List<Runnable> deferred = new CopyOnWriteArrayList<Runnable>();

    @Override
    public void runOnServerThread(Runnable task) {
        if (deferServerThread) {
            deferred.add(task);
        } else {
            task.run();
        }
    }

    @Override
    public ServerStatus serverStatus() {
        return status;
    }

    @Override
    public void broadcast(McText message) {
        broadcasts.add(message);
    }

    @Override
    public Optional<PlatformPlayer> findPlayer(UUID uuid) {
        return Optional.<PlatformPlayer>ofNullable(players.get(uuid));
    }

    @Override
    public Optional<PlatformPlayer> findPlayer(String name) {
        for (FakePlayer player : players.values()) {
            if (player.name().toLowerCase(Locale.ROOT).equals(name.toLowerCase(Locale.ROOT))) {
                return Optional.<PlatformPlayer>of(player);
            }
        }
        return Optional.empty();
    }

    @Override
    public List<PlatformPlayer> onlinePlayers() {
        return new ArrayList<PlatformPlayer>(players.values());
    }

    @Override
    public CompletableFuture<List<String>> executeConsoleCommand(String command) {
        consoleCommands.add(command);
        return CompletableFuture.completedFuture(new ArrayList<String>(consoleOutput));
    }

    @Override
    public Optional<CrashReportSummary> findCrashReport(long sinceEpochMillis) {
        return crashReport;
    }

    @Override
    public Optional<MapSupport> mapSupport() {
        return Optional.ofNullable(maps);
    }

    @Override
    public Optional<ItemSupport> itemSupport() {
        return Optional.ofNullable(items);
    }

    @Override
    public Optional<AssetSource> modAssets() {
        return Optional.ofNullable(mods);
    }

    /** The plain text of every broadcast, in order. */
    public List<String> broadcastTexts() {
        List<String> out = new ArrayList<String>();
        for (McText text : broadcasts) {
            out.add(text.toPlain());
        }
        return out;
    }
}
