package dev.robothanzo.discordsync.core;

import dev.robothanzo.discordsync.core.assets.AssetManager;
import dev.robothanzo.discordsync.core.assets.IconPackUpdate;
import dev.robothanzo.discordsync.core.bridge.ChatBridge;
import dev.robothanzo.discordsync.core.bridge.EventAnnouncer;
import dev.robothanzo.discordsync.core.command.DiscordCommand;
import dev.robothanzo.discordsync.core.config.ConfigManager;
import dev.robothanzo.discordsync.core.config.ConfigOption;
import dev.robothanzo.discordsync.core.config.DiscordSyncConfig;
import dev.robothanzo.discordsync.core.config.EventType;
import dev.robothanzo.discordsync.core.config.Options;
import dev.robothanzo.discordsync.core.config.WhitelistMode;
import dev.robothanzo.discordsync.core.discord.DiscordException;
import dev.robothanzo.discordsync.core.discord.DiscordGateway;
import dev.robothanzo.discordsync.core.discord.DiscordMessage;
import dev.robothanzo.discordsync.core.discord.JdaDiscordGateway;
import dev.robothanzo.discordsync.core.discord.SlashCommands;
import dev.robothanzo.discordsync.core.discord.SlashInvocation;
import dev.robothanzo.discordsync.core.discord.WebhookClient;
import dev.robothanzo.discordsync.core.http.HttpTransport;
import dev.robothanzo.discordsync.core.http.JdkHttpTransport;
import dev.robothanzo.discordsync.core.image.ImageMaps;
import dev.robothanzo.discordsync.core.item.ItemImages;
import dev.robothanzo.discordsync.core.item.ItemSnapshot;
import dev.robothanzo.discordsync.core.link.LinkManager;
import dev.robothanzo.discordsync.core.link.LinkStore;
import dev.robothanzo.discordsync.core.link.LinkedAccount;
import dev.robothanzo.discordsync.core.link.WhitelistPolicy;
import dev.robothanzo.discordsync.core.logging.CoreLogging;
import dev.robothanzo.discordsync.core.monitor.CrashMarker;
import dev.robothanzo.discordsync.core.monitor.ServerMonitor;
import dev.robothanzo.discordsync.core.monitor.ServerState;
import dev.robothanzo.discordsync.core.platform.CrashReportSummary;
import dev.robothanzo.discordsync.core.platform.DisconnectInfo;
import dev.robothanzo.discordsync.core.platform.Platform;
import dev.robothanzo.discordsync.core.platform.PlatformLogger;
import dev.robothanzo.discordsync.core.platform.PlatformPlayer;
import dev.robothanzo.discordsync.core.status.StatusPublisher;
import dev.robothanzo.discordsync.core.text.McColor;
import dev.robothanzo.discordsync.core.text.McText;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * DiscordSync's platform-independent engine. A platform adapter creates one, calls {@link #enable()} when the
 * server is about to start, and forwards game events to the {@code on...} methods. Nothing in here knows which
 * Minecraft version or mod loader it runs on.
 */
public final class DiscordSyncCore {

    public static final String HOMEPAGE_URL = "https://github.com/RobotHanzo/DiscordSync";
    public static final String ISSUES_URL = "https://github.com/RobotHanzo/DiscordSync/issues";

    private static final long HOUSEKEEPING_SECONDS = 5;
    private static final long RECONNECT_DELAY_SECONDS = 60;

    /** What a reload did: the config result and, once known, what happened to the Discord connection. */
    public static final class ReloadOutcome {
        private final ConfigManager.Result config;
        private final CompletableFuture<String> discord;

        ReloadOutcome(ConfigManager.Result config, CompletableFuture<String> discord) {
            this.config = config;
            this.discord = discord;
        }

        public ConfigManager.Result config() {
            return config;
        }

        /** Completes with a one line summary of the Discord restart. */
        public CompletableFuture<String> discord() {
            return discord;
        }
    }

    private final Platform platform;
    private final PlatformLogger logger;
    private final String version;
    private final DiscordGateway gateway;

    private final ConfigManager configManager;
    private final LinkStore linkStore;
    private final LinkManager linkManager;
    private final WebhookClient webhooks;
    private final AssetManager assets;
    private final ItemImages itemImages;
    private final ImageMaps imageMaps;
    private final ChatBridge bridge;
    private final EventAnnouncer announcer;
    private final ServerMonitor monitor;
    private final StatusPublisher statusPublisher;
    private final SlashCommands slashCommands;
    private final WhitelistPolicy whitelist;
    private final DiscordCommand commands;

    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(daemon("DiscordSync-Scheduler"));
    private final ExecutorService connector = Executors.newSingleThreadExecutor(daemon("DiscordSync-Connect"));
    private final AtomicInteger generation = new AtomicInteger();
    private final List<Runnable> whenReady = new ArrayList<Runnable>();
    private final Set<UUID> turnedAway = ConcurrentHashMap.newKeySet();
    /** The admins who were told about a newer inventory icon pack ("uuid/revision"), so that it is said once. */
    private final Set<String> iconUpdateTold = ConcurrentHashMap.newKeySet();
    private final Thread shutdownHook;

    private volatile boolean enabled;
    private volatile boolean reloading;

    /** Production constructor: real JDA, real clock, real environment. */
    public DiscordSyncCore(Platform platform, String version) {
        this(platform, version, new JdaDiscordGateway(platform.logger()),
            new JdkHttpTransport("DiscordBot (" + HOMEPAGE_URL + ", " + version + ")"), Clock.systemUTC(),
            System.getenv());
    }

    /** Constructor with every collaborator injectable, used by tests. */
    public DiscordSyncCore(Platform platform, String version, DiscordGateway gateway, HttpTransport http, Clock clock,
                           Map<String, String> environment) {
        this.platform = platform;
        this.logger = platform.logger();
        this.version = version;
        this.gateway = gateway;

        Path dir = platform.dataDirectory();
        this.configManager = new ConfigManager(dir.resolve("config.yml"), version, logger, environment);
        this.linkStore = new LinkStore(dir.resolve("links.json"), logger);
        this.linkManager = new LinkManager(linkStore, clock, new java.util.function.IntSupplier() {
            @Override
            public int getAsInt() {
                return configManager.get().get(Options.LINK_EXPIRY);
            }
        });
        this.webhooks = new WebhookClient(http, logger);
        this.assets = new AssetManager(platform, configManager::get, http);
        this.assets.whenInventoryIconUpdateFound(update -> recommendIconUpdateToAdmins());
        this.itemImages = new ItemImages(configManager::get, assets, logger);
        this.imageMaps = new ImageMaps(platform, configManager::get, http, clock);
        this.bridge = new ChatBridge(platform, configManager::get, gateway, webhooks, linkStore, imageMaps, itemImages);
        this.announcer = new EventAnnouncer(configManager::get, gateway, logger);
        this.monitor = new ServerMonitor(platform, configManager::get, new MonitorSink(), new CrashMarker(dir.resolve(".running")),
            clock);
        this.statusPublisher = new StatusPublisher(platform, configManager::get, gateway, monitor, clock);
        this.slashCommands = new SlashCommands(platform, configManager::get, linkManager, monitor);
        this.whitelist = new WhitelistPolicy(configManager::get, linkManager, gateway, logger);
        this.commands = new DiscordCommand(this);
        this.shutdownHook = new Thread(new Runnable() {
            @Override
            public void run() {
                onJvmExit();
            }
        }, "DiscordSync-Shutdown");
        this.linkManager.setListener(new LinkSync());
    }

    // ------------------------------------------------------------------ accessors (used by commands)

    public String version() {
        return version;
    }

    public Platform platform() {
        return platform;
    }

    public ConfigManager configManager() {
        return configManager;
    }

    public DiscordSyncConfig config() {
        return configManager.get();
    }

    public LinkManager links() {
        return linkManager;
    }

    public ServerMonitor monitor() {
        return monitor;
    }

    public DiscordGateway gateway() {
        return gateway;
    }

    public ChatBridge bridge() {
        return bridge;
    }

    /** Discord images as in-game maps (used by {@code /discord map}). */
    public ImageMaps images() {
        return imageMaps;
    }

    /** The textures item pictures are drawn from. */
    public AssetManager assets() {
        return assets;
    }

    /** The {@code /discord} command implementation for the platform adapter to register. */
    public DiscordCommand commands() {
        return commands;
    }

    // ------------------------------------------------------------------ lifecycle

    /** Loads configuration and data, starts monitoring and connects to Discord in the background. */
    public synchronized void enable() {
        if (enabled) {
            return;
        }
        enabled = true;
        CoreLogging.install(logger, false);
        try {
            Files.createDirectories(platform.dataDirectory());
        } catch (IOException e) {
            logger.error("Could not create " + platform.dataDirectory(), e);
        }
        configManager.load();
        CoreLogging.setDebug(config().get(Options.DEBUG));
        linkStore.load();
        configManager.addListener(new ConfigManager.Listener() {
            @Override
            public void onConfigChanged(DiscordSyncConfig previous, DiscordSyncConfig current,
                                        Set<ConfigOption<?>> changed) {
                applyConfigChange(current, changed);
            }
        });
        if (config().get(Options.WATCH_CONFIG)) {
            configManager.startWatching();
        }
        scheduler.scheduleWithFixedDelay(new Runnable() {
            @Override
            public void run() {
                housekeeping();
            }
        }, HOUSEKEEPING_SECONDS, HOUSEKEEPING_SECONDS, TimeUnit.SECONDS);
        try {
            Runtime.getRuntime().addShutdownHook(shutdownHook);
        } catch (IllegalStateException ignored) {
            // JVM is already shutting down
        }
        monitor.serverStarting();
        assets.refresh();
        connect();
    }

    /** Stops everything and closes the Discord connection. Safe to call more than once. */
    public synchronized void disable() {
        if (!enabled) {
            return;
        }
        enabled = false;
        generation.incrementAndGet();
        configManager.stopWatching();
        scheduler.shutdownNow();
        try {
            Runtime.getRuntime().removeShutdownHook(shutdownHook);
        } catch (IllegalStateException ignored) {
            // JVM is shutting down; the hook is already running or will
        }
        gateway.shutdown(3000);
        webhooks.shutdown();
        itemImages.shutdown();
        imageMaps.shutdown();
        assets.shutdown();
        connector.shutdownNow();
    }

    private void housekeeping() {
        try {
            monitor.checkWatchdog();
            statusPublisher.tick();
        } catch (RuntimeException e) {
            logger.error("DiscordSync housekeeping failed", e);
        }
    }

    // ------------------------------------------------------------------ Discord connection

    /** Reloads the configuration from disk and restarts the Discord connection. */
    public ReloadOutcome reload() {
        reloading = true;
        ConfigManager.Result result;
        try {
            result = configManager.reload();
        } finally {
            reloading = false;
        }
        if (!result.isOk()) {
            return new ReloadOutcome(result, CompletableFuture.completedFuture(
                "The Discord connection was left as it was because the configuration has errors."));
        }
        CoreLogging.setDebug(config().get(Options.DEBUG));
        updateConfigWatcher();
        assets.refresh();
        return new ReloadOutcome(result, restartDiscord());
    }

    /** Drops the current Discord connection (if any) and connects again with the current configuration. */
    public CompletableFuture<String> restartDiscord() {
        return connect();
    }

    private CompletableFuture<String> connect() {
        final int attemptGeneration = generation.incrementAndGet();
        final CompletableFuture<String> outcome = new CompletableFuture<String>();
        submitConnect(attemptGeneration, outcome);
        return outcome;
    }

    private void submitConnect(final int attemptGeneration, final CompletableFuture<String> outcome) {
        try {
            connector.execute(new Runnable() {
                @Override
                public void run() {
                    attemptConnect(attemptGeneration, outcome);
                }
            });
        } catch (RuntimeException e) {
            outcome.complete("DiscordSync is shutting down.");
        }
    }

    private void attemptConnect(final int attemptGeneration, final CompletableFuture<String> outcome) {
        if (attemptGeneration != generation.get() || !enabled) {
            outcome.complete("A newer restart superseded this one.");
            return;
        }
        DiscordSyncConfig cfg = config();
        String token = cfg.get(Options.TOKEN).trim();
        if (token.isEmpty()) {
            gateway.shutdown(3000);
            logger.warn("No Discord bot token is set. Set discord.token in " + configManager.file().getFileName()
                + " (or the " + ConfigManager.TOKEN_ENV + " environment variable) and run /discord reload.");
            outcome.complete("Discord is not configured: no bot token set.");
            return;
        }
        if (cfg.get(Options.CHAT_CHANNEL).isEmpty()) {
            logger.warn("discord.chat-channel-id is not set, so chat will not be synced yet.");
        }
        try {
            gateway.connect(token, cfg.get(Options.GUILD_ID), true, new GatewayListener());
            outcome.complete("Connected to Discord as " + gateway.botName() + ".");
        } catch (DiscordException e) {
            logger.error("Discord connection failed: " + e.getMessage());
            if (e.isRetryable()) {
                logger.info("Trying again in " + RECONNECT_DELAY_SECONDS + " seconds.");
                outcome.complete("Could not connect (" + e.getMessage() + "); retrying every "
                    + RECONNECT_DELAY_SECONDS + "s.");
                scheduleRetry(attemptGeneration, outcome);
            } else {
                outcome.complete("Could not connect: " + e.getMessage());
            }
        }
    }

    private void scheduleRetry(final int attemptGeneration, final CompletableFuture<String> outcome) {
        try {
            scheduler.schedule(new Runnable() {
                @Override
                public void run() {
                    submitConnect(attemptGeneration, outcome);
                }
            }, RECONNECT_DELAY_SECONDS, TimeUnit.SECONDS);
        } catch (RuntimeException ignored) {
            // scheduler already shut down
        }
    }

    private void handleReady() {
        logger.info("Discord is ready.");
        statusPublisher.reset();
        bridge.refreshWebhook();
        registerSlashCommands();
        List<Runnable> toRun;
        synchronized (whenReady) {
            toRun = new ArrayList<Runnable>(whenReady);
            whenReady.clear();
        }
        for (Runnable task : toRun) {
            task.run();
        }
        statusPublisher.publishNow();
    }

    private void registerSlashCommands() {
        DiscordSyncConfig cfg = config();
        gateway.registerCommands(cfg.get(Options.GUILD_ID), slashCommands.specs()).whenComplete((ok, error) -> {
            if (error != null) {
                logger.warn("Could not register the Discord slash commands: " + error.getMessage()
                    + ". Invite the bot with the applications.commands scope, and set discord.guild-id.");
            }
        });
    }

    /** Runs the task now when Discord is connected, otherwise as soon as it becomes ready. */
    private void announceWhenReady(Runnable task) {
        synchronized (whenReady) {
            if (!gateway.isConnected()) {
                whenReady.add(task);
                return;
            }
        }
        task.run();
    }

    private final class GatewayListener implements DiscordGateway.Listener {
        @Override
        public void onReady() {
            handleReady();
        }

        @Override
        public void onMessage(DiscordMessage message) {
            try {
                bridge.onDiscordMessage(message);
            } catch (RuntimeException e) {
                logger.error("Failed to relay a Discord message", e);
            }
        }

        @Override
        public void onCommand(SlashInvocation invocation) {
            slashCommands.handle(invocation);
        }

        @Override
        public void onDisconnected(String reason) {
            logger.warn("Lost the Discord connection (" + reason + "); reconnecting automatically.");
        }
    }

    // ------------------------------------------------------------------ configuration changes

    private void applyConfigChange(DiscordSyncConfig current, Set<ConfigOption<?>> changed) {
        CoreLogging.setDebug(current.get(Options.DEBUG));
        if (changed.contains(Options.WATCH_CONFIG)) {
            updateConfigWatcher();
        }
        if (reloading || !enabled) {
            return; // /discord reload restarts the connection itself
        }
        for (ConfigOption<?> option : changed) {
            if (option.path().startsWith("items.") || option.equals(Options.ASSETS_DOWNLOAD)
                || option.equals(Options.ASSETS_PACKS)) {
                assets.refresh(); // textures are only needed (and downloaded) while item pictures are on
                break;
            }
        }
        for (ConfigOption<?> option : changed) {
            if (option.requiresReconnect()) {
                logger.info("Applying " + option.path() + ": reconnecting to Discord...");
                restartDiscord().thenAccept(message -> logger.info(message));
                return;
            }
        }
        if (!gateway.isConnected()) {
            return;
        }
        boolean webhookChanged = false;
        boolean commandsChanged = false;
        boolean statusChanged = false;
        for (ConfigOption<?> option : changed) {
            String path = option.path();
            webhookChanged |= path.startsWith("webhook.") || option.equals(Options.CHAT_CHANNEL);
            commandsChanged |= path.startsWith("commands.") || option.equals(Options.LINKING_ENABLED);
            statusChanged |= path.startsWith("presence.") || path.startsWith("topic.")
                || option.equals(Options.CHAT_CHANNEL);
        }
        if (webhookChanged) {
            bridge.refreshWebhook();
        }
        if (commandsChanged) {
            registerSlashCommands();
        }
        if (statusChanged) {
            statusPublisher.reset();
            statusPublisher.publishNow();
        }
    }

    private void updateConfigWatcher() {
        if (config().get(Options.WATCH_CONFIG)) {
            configManager.startWatching();
        } else {
            configManager.stopWatching();
        }
    }

    // ------------------------------------------------------------------ server events (called by the platform)

    public void onServerStarted() {
        monitor.serverStarted();
    }

    public void onServerStopping() {
        monitor.serverStopping();
    }

    /** The server has stopped: announce it (or the crash), then shut DiscordSync down. */
    public void onServerStopped() {
        monitor.serverStopped();
        disable();
    }

    /** Called on every server tick from the main thread. */
    public void onServerTick() {
        monitor.heartbeat();
    }

    private void onJvmExit() {
        if (monitor.state() != ServerState.STOPPED) {
            monitor.jvmExiting();
        }
        gateway.shutdown(2000);
        webhooks.shutdown();
    }

    // ------------------------------------------------------------------ player events (called by the platform)

    public void onPlayerJoin(final PlatformPlayer player) {
        whitelist.evaluate(player).whenComplete((decision, error) -> {
            if (error != null || decision.isAllowed()) {
                announcer.announcePlayer(EventType.JOIN, player.name());
                recommendIconUpdate(player);
                return;
            }
            turnedAway.add(player.uuid());
            logger.info("Turned away " + player.name() + ": their Discord account is not linked"
                + " (or lacks a required role).");
            final McText message = decision.kickMessage();
            platform.runOnServerThread(new Runnable() {
                @Override
                public void run() {
                    player.kick(message);
                }
            });
        });
    }

    /** The check just found a newer pack: tells the admins who are online (the others hear when they join). */
    private void recommendIconUpdateToAdmins() {
        for (PlatformPlayer player : platform.onlinePlayers()) {
            recommendIconUpdate(player);
        }
    }

    /** Tells an admin, once, that a newer inventory icon pack can be installed with one click. */
    private void recommendIconUpdate(final PlatformPlayer player) {
        Optional<IconPackUpdate> update = assets.inventoryIconUpdate();
        if (!update.isPresent() || player.permissionLevel() < config().get(Options.ADMIN_OP_LEVEL)
            || !iconUpdateTold.add(player.uuid() + "/" + update.get().latestRevision())) {
            return;
        }
        final McText message = McText.of("[DiscordSync] ").color(McColor.GOLD)
            .append(McText.of(update.get().summary() + " ").color(McColor.GRAY))
            .append(McText.of("[Update now]").color(McColor.GREEN).onClickRun("/discord update-icons")
                .onHover("&7Install revision " + update.get().latestRevision() + " of the inventory icon pack"));
        platform.runOnServerThread(new Runnable() {
            @Override
            public void run() {
                player.sendMessage(message);
            }
        });
    }

    public void onPlayerQuit(PlatformPlayer player, DisconnectInfo info) {
        if (turnedAway.remove(player.uuid())) {
            return; // never announced as joining, so do not announce them leaving
        }
        Map<String, String> values = new HashMap<String, String>();
        values.put("player", player.name());
        values.put("reason", info.reason());
        switch (info.kind()) {
            case TIMEOUT:
                announcer.announce(EventType.TIMEOUT, values);
                break;
            case KICKED:
                announcer.announce(EventType.KICK, values);
                break;
            default:
                announcer.announce(EventType.LEAVE, values);
        }
    }

    public void onPlayerChat(PlatformPlayer player, String message) {
        bridge.onMinecraftChat(player, message);
    }

    /**
     * A chat line together with what the player held when they sent it. The platform passes the item only for lines
     * that contain the item token ({@code items.token}); the bridge then shows the item's name and pictures of it.
     *
     * @param heldItem the held item, or {@code null} for an empty hand or a line without the token
     */
    public void onPlayerChat(PlatformPlayer player, String message, ItemSnapshot heldItem) {
        bridge.onMinecraftChat(player, message, heldItem);
    }

    public void onPlayerDeath(PlatformPlayer player, String deathMessage) {
        Map<String, String> values = new HashMap<String, String>();
        values.put("player", player.name());
        values.put("message", deathMessage);
        announcer.announce(EventType.DEATH, values);
    }

    public void onPlayerAdvancement(PlatformPlayer player, String advancement, String description) {
        Map<String, String> values = new HashMap<String, String>();
        values.put("player", player.name());
        values.put("advancement", advancement);
        values.put("description", description);
        announcer.announce(EventType.ADVANCEMENT, values);
    }

    // ------------------------------------------------------------------ monitor -> Discord

    private static void await(CompletableFuture<?> future, long millis) {
        try {
            future.get(millis, TimeUnit.MILLISECONDS);
        } catch (Exception ignored) {
            // best effort: the server must not hang because Discord is slow
        }
    }

    private final class MonitorSink implements ServerMonitor.Sink {
        @Override
        public void started(final long secondsToStart) {
            announceWhenReady(new Runnable() {
                @Override
                public void run() {
                    Map<String, String> values = new HashMap<String, String>();
                    values.put("seconds", String.valueOf(secondsToStart));
                    announcer.announce(EventType.SERVER_START, values);
                    statusPublisher.publishNow();
                }
            });
        }

        @Override
        public void stopped() {
            CompletableFuture<Void> sent = announcer.announce(EventType.SERVER_STOP, Collections.<String, String>emptyMap());
            await(statusPublisher.publishOffline(), 2000);
            await(sent, 4000);
        }

        @Override
        public void crashed(CrashReportSummary report) {
            // Always leave a trace in the server log, even when Discord is unreachable.
            logger.warn("Server crash detected: " + report.description()
                + (report.exception().isEmpty() ? "" : " (" + report.exception() + ")")
                + (report.fileName().isEmpty() ? "" : " - see crash-reports/" + report.fileName()));
            Map<String, String> values = new HashMap<String, String>();
            values.put("description", report.description());
            values.put("exception", report.exception());
            values.put("report", report.fileName());
            CompletableFuture<Void> sent = announcer.announce(EventType.CRASH, values, report.exception());
            await(statusPublisher.publishOffline(), 2000);
            await(sent, 5000);
        }

        @Override
        public void uncleanPreviousShutdown() {
            announceWhenReady(new Runnable() {
                @Override
                public void run() {
                    announcer.announce(EventType.UNCLEAN_SHUTDOWN, Collections.<String, String>emptyMap());
                }
            });
        }

        @Override
        public void hung(long secondsWithoutTick, String mainThreadStack) {
            logger.warn("The server has not ticked for " + secondsWithoutTick + "s (frozen?). Main thread:\n"
                + mainThreadStack);
            Map<String, String> values = new HashMap<String, String>();
            values.put("seconds", String.valueOf(secondsWithoutTick));
            announcer.announce(EventType.HANG, values, mainThreadStack);
        }

        @Override
        public void recovered(long secondsFrozen) {
            Map<String, String> values = new HashMap<String, String>();
            values.put("seconds", String.valueOf(secondsFrozen));
            announcer.announce(EventType.RECOVER, values);
        }
    }

    // ------------------------------------------------------------------ linking side effects

    private final class LinkSync implements LinkManager.Listener {
        @Override
        public void onLinked(LinkedAccount account) {
            DiscordSyncConfig cfg = config();
            String role = cfg.get(Options.LINKED_ROLE);
            if (!role.isEmpty() && !cfg.get(Options.GUILD_ID).isEmpty() && gateway.isConnected()) {
                gateway.addRole(cfg.get(Options.GUILD_ID), account.discordId(), role).exceptionally(error -> {
                    logger.warn("Could not give the linked role to " + account.name() + ": " + error.getMessage());
                    return null;
                });
            }
            notifyPlayer(account, "&aYour Minecraft account is now linked to your Discord account.");
        }

        @Override
        public void onUnlinked(LinkedAccount account) {
            DiscordSyncConfig cfg = config();
            String role = cfg.get(Options.LINKED_ROLE);
            if (!role.isEmpty() && !cfg.get(Options.GUILD_ID).isEmpty() && gateway.isConnected()) {
                gateway.removeRole(cfg.get(Options.GUILD_ID), account.discordId(), role).exceptionally(error -> {
                    logger.warn("Could not remove the linked role from " + account.name() + ": " + error.getMessage());
                    return null;
                });
            }
            notifyPlayer(account, "&eYour Minecraft account is no longer linked to Discord.");
            if (cfg.get(Options.WHITELIST_MODE) != WhitelistMode.OFF) {
                final Optional<PlatformPlayer> online = platform.findPlayer(account.uuid());
                if (online.isPresent()) {
                    final PlatformPlayer player = online.get();
                    whitelist.evaluate(player).thenAccept(decision -> {
                        if (!decision.isAllowed()) {
                            turnedAway.add(player.uuid());
                            final McText message = decision.kickMessage();
                            platform.runOnServerThread(new Runnable() {
                                @Override
                                public void run() {
                                    player.kick(message);
                                }
                            });
                        }
                    });
                }
            }
        }

        private void notifyPlayer(LinkedAccount account, String legacyMessage) {
            Optional<PlatformPlayer> player = platform.findPlayer(account.uuid());
            if (player.isPresent()) {
                player.get().sendMessage(McText.fromLegacy(legacyMessage));
            }
        }
    }

    private static ThreadFactory daemon(final String name) {
        return new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, name);
                t.setDaemon(true);
                return t;
            }
        };
    }

}
