package dev.robothanzo.discordsync.forge.v1_7_10.platform;

import dev.robothanzo.discordsync.forge.v1_7_10.item.icon.PaintedTextures;
import dev.robothanzo.discordsync.forge.v1_7_10.chat.TextConverter;
import dev.robothanzo.discordsync.forge.v1_7_10.command.CapturingCommandSender;
import dev.robothanzo.discordsync.forge.v1_7_10.item.Forge1710Items;
import dev.robothanzo.discordsync.forge.v1_7_10.map.Forge1710Maps;
import dev.robothanzo.discordsync.forge.v1_7_10.map.MapViews;
import dev.robothanzo.discordsync.core.assets.AssetSource;
import dev.robothanzo.discordsync.core.assets.ClassLoaderAssetSource;
import dev.robothanzo.discordsync.core.assets.DirectoryAssetSource;
import dev.robothanzo.discordsync.core.assets.LayeredAssetSource;
import dev.robothanzo.discordsync.core.platform.CrashReportSummary;
import dev.robothanzo.discordsync.core.platform.CrashReports;
import dev.robothanzo.discordsync.core.platform.ItemSupport;
import dev.robothanzo.discordsync.core.platform.MapSupport;
import dev.robothanzo.discordsync.core.platform.Platform;
import dev.robothanzo.discordsync.core.platform.PlatformLogger;
import dev.robothanzo.discordsync.core.platform.PlatformPlayer;
import dev.robothanzo.discordsync.core.platform.ServerStatus;
import dev.robothanzo.discordsync.core.text.McText;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * The Minecraft Forge 1.7.10 implementation of the core's {@link Platform}.
 *
 * <p>1.7.10 has no built-in "run this on the main thread" facility, so tasks are queued here and drained by the tick
 * handler. Online players and the status snapshot are mirrored into thread-safe structures on the server thread, so
 * the Discord threads can read them without touching live game state.
 */
public final class Forge1710Platform implements Platform {

    private static final int STATUS_REFRESH_TICKS = 20;
    private static final int MAX_TASKS_PER_TICK = 500;

    private final MinecraftServer server;
    private final Path dataDirectory;
    private final PlatformLogger logger = new Log4jPlatformLogger();
    private final Queue<Runnable> tasks = new ConcurrentLinkedQueue<Runnable>();
    private final ConcurrentHashMap<UUID, EntityPlayerMP> playersByUuid = new ConcurrentHashMap<UUID, EntityPlayerMP>();
    private final ConcurrentHashMap<String, EntityPlayerMP> playersByName = new ConcurrentHashMap<String, EntityPlayerMP>();
    private final Forge1710Maps maps;
    private final Forge1710Items items;

    private volatile ServerStatus status = ServerStatus.empty();
    private int ticksSinceStatus;

    public Forge1710Platform(MinecraftServer server, Path dataDirectory) {
        this.server = server;
        this.dataDirectory = dataDirectory;
        this.maps = new Forge1710Maps(server, logger);
        this.items = new Forge1710Items(logger);
    }

    // ------------------------------------------------------------------ Platform

    @Override
    public String platformName() {
        return "Forge 1.7.10";
    }

    @Override
    public String minecraftVersion() {
        return "1.7.10";
    }

    @Override
    public PlatformLogger logger() {
        return logger;
    }

    @Override
    public Path dataDirectory() {
        return dataDirectory;
    }

    @Override
    public boolean isOnlineMode() {
        return server.isServerInOnlineMode();
    }

    @Override
    public void runOnServerThread(Runnable task) {
        tasks.add(task);
    }

    @Override
    public ServerStatus serverStatus() {
        return status;
    }

    @Override
    public void broadcast(final McText message) {
        runOnServerThread(new Runnable() {
            @Override
            public void run() {
                // Also logs to the console, exactly like vanilla chat.
                server.getConfigurationManager().sendChatMsg(TextConverter.toComponent(message));
            }
        });
    }

    @Override
    public Optional<PlatformPlayer> findPlayer(UUID uuid) {
        EntityPlayerMP player = playersByUuid.get(uuid);
        return player == null ? Optional.<PlatformPlayer>empty() : Optional.<PlatformPlayer>of(wrap(player));
    }

    @Override
    public Optional<PlatformPlayer> findPlayer(String name) {
        EntityPlayerMP player = playersByName.get(name.toLowerCase(Locale.ROOT));
        return player == null ? Optional.<PlatformPlayer>empty() : Optional.<PlatformPlayer>of(wrap(player));
    }

    @Override
    public List<PlatformPlayer> onlinePlayers() {
        List<PlatformPlayer> online = new ArrayList<PlatformPlayer>();
        for (EntityPlayerMP player : playersByUuid.values()) {
            online.add(wrap(player));
        }
        return online;
    }

    @Override
    public CompletableFuture<List<String>> executeConsoleCommand(final String command) {
        final CompletableFuture<List<String>> result = new CompletableFuture<List<String>>();
        runOnServerThread(new Runnable() {
            @Override
            public void run() {
                CapturingCommandSender sender = new CapturingCommandSender(server);
                try {
                    server.getCommandManager().executeCommand(sender, command);
                    result.complete(sender.lines());
                } catch (Throwable t) {
                    result.completeExceptionally(t);
                }
            }
        });
        return result;
    }

    @Override
    public Optional<CrashReportSummary> findCrashReport(long sinceEpochMillis) {
        return CrashReports.findLatest(Paths.get("crash-reports"), sinceEpochMillis);
    }

    @Override
    public Optional<MapSupport> mapSupport() {
        return Optional.<MapSupport>of(maps);
    }

    @Override
    public Optional<ItemSupport> itemSupport() {
        return Optional.<ItemSupport>of(items);
    }

    /**
     * Forge puts every installed mod on one class loader, and a mod's textures sit next to its classes in its jar, so
     * asking that loader finds the icons of every modded item. Modpacks also hand textures to clients through TX
     * Loader's folders ({@code config/txloader/forceload} and {@code config/txloader/load}, one folder per resource
     * domain); those override the mods' own files, so a server that has the folders draws what its players see.
     */
    @Override
    public Optional<AssetSource> modAssets() {
        List<AssetSource> layers = new ArrayList<AssetSource>();
        layers.add(new DirectoryAssetSource(Paths.get("config", "txloader", "forceload")));
        layers.add(new DirectoryAssetSource(Paths.get("config", "txloader", "load")));
        layers.add(new ClassLoaderAssetSource(Forge1710Platform.class.getClassLoader()));
        return Optional.<AssetSource>of(new LayeredAssetSource(layers));
    }

    @Override
    public AssetSource withGeneratedAssets(AssetSource installed) {
        return new PaintedTextures(installed, Forge1710Platform.class.getClassLoader());
    }

    public Forge1710Items items() {
        return items;
    }

    public MapViews mapViews() {
        return maps.views();
    }

    // ------------------------------------------------------------------ server thread hooks

    public ForgePlayer wrap(EntityPlayerMP player) {
        return new ForgePlayer(player, this);
    }

    public void playerJoined(EntityPlayerMP player) {
        playersByUuid.put(player.getGameProfile().getId(), player);
        playersByName.put(player.getCommandSenderName().toLowerCase(Locale.ROOT), player);
        refreshStatus();
    }

    public void playerLeft(EntityPlayerMP player) {
        playersByUuid.remove(player.getGameProfile().getId());
        playersByName.remove(player.getCommandSenderName().toLowerCase(Locale.ROOT));
        refreshStatus();
    }

    /** Runs queued tasks; called at the start of every server tick. */
    public void drainTasks() {
        Runnable task;
        int ran = 0;
        while (ran++ < MAX_TASKS_PER_TICK && (task = tasks.poll()) != null) {
            try {
                task.run();
            } catch (RuntimeException e) {
                logger.error("A DiscordSync task failed on the server thread", e);
            }
        }
    }

    /** Called at the end of every server tick. */
    public void tickFinished() {
        if (++ticksSinceStatus >= STATUS_REFRESH_TICKS) {
            ticksSinceStatus = 0;
            refreshStatus();
        }
    }

    private void refreshStatus() {
        List<String> names = new ArrayList<String>();
        for (Object o : server.getConfigurationManager().playerEntityList) {
            names.add(((EntityPlayerMP) o).getCommandSenderName());
        }
        long[] times = server.tickTimeArray;
        long total = 0;
        for (long t : times) {
            total += t;
        }
        double msptValue = times.length == 0 ? Double.NaN : total / (double) times.length / 1_000_000.0;
        double tps = Double.isNaN(msptValue) ? Double.NaN : Math.min(20.0, msptValue <= 0 ? 20.0 : 1000.0 / msptValue);
        status = new ServerStatus(names.size(), server.getMaxPlayers(), names, tps, msptValue, server.getMOTD());
    }
}
