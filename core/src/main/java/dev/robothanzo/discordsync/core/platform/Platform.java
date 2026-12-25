package dev.robothanzo.discordsync.core.platform;

import dev.robothanzo.discordsync.core.assets.AssetSource;
import dev.robothanzo.discordsync.core.text.McText;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Everything the core needs from the game it is running on. A new Minecraft version or mod loader only has to
 * implement this interface and forward its events to {@code DiscordSyncCore}; no core logic is version specific.
 *
 * <p>Unless stated otherwise every method may be called from any thread.
 */
public interface Platform {

    /** Human readable platform name, e.g. {@code "Forge 1.7.10"}. */
    String platformName();

    /** The Minecraft version, e.g. {@code "1.7.10"}. */
    String minecraftVersion();

    PlatformLogger logger();

    /** Directory for config, link data and the crash marker. Created by the core when missing. */
    Path dataDirectory();

    /** Whether the server authenticates players with Mojang (premium UUIDs) rather than offline-mode UUIDs. */
    boolean isOnlineMode();

    /** Runs the task on the main server thread (next tick if called from another thread). */
    void runOnServerThread(Runnable task);

    /** An immutable snapshot of the server; cheap and safe to call from any thread. */
    ServerStatus serverStatus();

    /** Sends a message to every online player and the console. */
    void broadcast(McText message);

    Optional<PlatformPlayer> findPlayer(UUID uuid);

    Optional<PlatformPlayer> findPlayer(String name);

    /** Everyone who is online now, as a snapshot that stays valid when someone leaves. */
    List<PlatformPlayer> onlinePlayers();

    /**
     * Executes a command as the console and completes with the lines it printed. The command must run on the
     * server thread; the returned future completes on any thread.
     */
    CompletableFuture<List<String>> executeConsoleCommand(String command);

    /** The newest crash report written at or after {@code sinceEpochMillis}, if the platform keeps them. */
    Optional<CrashReportSummary> findCrashReport(long sinceEpochMillis);

    // ------------------------------------------------------------------ optional capabilities

    /**
     * Showing Discord images on in-game maps. Empty when this platform cannot (the {@code [map]} buttons and
     * {@code /discord map} are then unavailable).
     */
    default Optional<MapSupport> mapSupport() {
        return Optional.empty();
    }

    /**
     * Sharing the held item with {@code [item]}. Empty when this platform cannot (the token is then left alone).
     */
    default Optional<ItemSupport> itemSupport() {
        return Optional.empty();
    }

    /**
     * The textures that ship with the installed mods (on a modded server that is every mod's own resources), used for
     * item pictures. Vanilla textures are not expected here; they are downloaded or supplied as a resource pack.
     */
    default Optional<AssetSource> modAssets() {
        return Optional.empty();
    }

    /**
     * What item icons are drawn from, given everything that is installed. An adapter can add textures that are in no
     * file, such as the ones a mod paints on the client out of other textures.
     */
    default AssetSource withGeneratedAssets(AssetSource installed) {
        return installed;
    }
}
