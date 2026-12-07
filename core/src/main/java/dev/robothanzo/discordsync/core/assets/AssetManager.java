package dev.robothanzo.discordsync.core.assets;

import dev.robothanzo.discordsync.core.config.DiscordSyncConfig;
import dev.robothanzo.discordsync.core.config.Options;
import dev.robothanzo.discordsync.core.http.HttpTransport;
import dev.robothanzo.discordsync.core.platform.Platform;
import dev.robothanzo.discordsync.core.platform.PlatformLogger;
import dev.robothanzo.discordsync.core.render.TextureLibrary;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Puts together the textures and font that item pictures are drawn from: configured resource packs, the optional
 * inventory icon pack, installed mod assets, and the vanilla client jar.
 * Everything happens on a background thread because the first download can take a while; until it is done
 * {@link #library()} is empty and item pictures are simply skipped.
 */
public final class AssetManager {

    private final Platform platform;
    private final Supplier<DiscordSyncConfig> config;
    private final HttpTransport http;
    private final PlatformLogger logger;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "DiscordSync-Assets");
            t.setDaemon(true);
            return t;
        }
    });

    private final List<ZipAssetSource> open = new ArrayList<ZipAssetSource>();
    private int generation;
    private CompletableFuture<String> iconUpdate;
    private boolean updateChecksScheduled;
    private volatile InventoryIconPack.Installed installedPack;
    private volatile IconPackUpdate recommendedUpdate;
    private volatile TextureLibrary library;
    private volatile String status = "not loaded";

    public AssetManager(Platform platform, Supplier<DiscordSyncConfig> config, HttpTransport http) {
        this.platform = platform;
        this.config = config;
        this.http = http;
        this.logger = platform.logger();
    }

    /** The textures, once they are ready. */
    public Optional<TextureLibrary> library() {
        return Optional.ofNullable(library);
    }

    /** A one line description of the state, for {@code /discord status}. */
    public String status() {
        return status;
    }

    // ------------------------------------------------------------------ inventory icon pack

    /** How often the pack list is read for a newer revision. */
    private static final long UPDATE_CHECK_SECONDS = TimeUnit.DAYS.toSeconds(1);

    /**
     * Installs the inventory icon pack, or brings the installed one up to date, and queues an asset refresh. The
     * result is a sentence for the admin: what was installed, or that nothing newer exists.
     */
    public synchronized CompletableFuture<String> updateInventoryIcons() {
        if (iconUpdate != null && !iconUpdate.isDone()) {
            return iconUpdate;
        }
        final CompletableFuture<String> result = new CompletableFuture<String>();
        iconUpdate = result;
        if (worker.isShutdown()) {
            result.completeExceptionally(new IOException("The item texture loader is stopped."));
            return result;
        }
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    result.complete(installOrUpdate());
                } catch (IOException | RuntimeException e) {
                    result.completeExceptionally(e);
                }
            }
        });
        return result;
    }

    /** Looks for a newer revision of the installed pack now (it also happens daily), and says when it is done. */
    public CompletableFuture<Void> checkInventoryIconUpdate() {
        final CompletableFuture<Void> result = new CompletableFuture<Void>();
        try {
            worker.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        checkForUpdate();
                        result.complete(null);
                    } catch (RuntimeException e) {
                        result.completeExceptionally(e);
                    }
                }
            });
        } catch (RuntimeException e) {
            result.completeExceptionally(e); // stopped
        }
        return result;
    }

    /** The newer pack that was last found for the installed one, when there is one. */
    public Optional<IconPackUpdate> inventoryIconUpdate() {
        return Optional.ofNullable(recommendedUpdate);
    }

    /** One line for {@code /discord status}: which pack is installed and whether a newer one is out. */
    public String inventoryIconStatus() {
        InventoryIconPack.Installed installed = installedPack;
        if (installed == null) {
            return "not installed (/discord update-icons installs it)";
        }
        IconPackUpdate update = recommendedUpdate;
        return installed.describe() + (update == null ? ""
            : "; revision " + update.latestRevision() + " is available (/discord update-icons)");
    }

    /** Whether an inventory icon pack is installed. */
    public boolean hasInventoryIcons() {
        return installedPack != null;
    }

    /** A pack list and pack of this project's own, as opposed to a pack from a link the admin set. */
    private boolean isManaged(DiscordSyncConfig cfg) {
        String url = cfg.get(Options.ASSETS_INVENTORY_ICONS_URL).trim();
        return url.isEmpty() || url.equals(Options.LEGACY_ICON_PACK_URL) || url.equals(Options.BUILT_IN_ICON_PACK_URL);
    }

    private String installOrUpdate() throws IOException {
        DiscordSyncConfig cfg = config.get();
        Path target = InventoryIconPack.locate(platform.dataDirectory());
        InventoryIconPack.Installed installed = InventoryIconPack.readInstalled(target);
        if (!isManaged(cfg)) { // the admin's own pack: installed once, never replaced behind their back
            String url = cfg.get(Options.ASSETS_INVENTORY_ICONS_URL).trim();
            if (installed != null) {
                return "An inventory icon pack is already installed. DiscordSync only updates the pack it manages "
                    + "(leave assets.inventory-icons-url blank); to change this one, replace the file by hand.";
            }
            fetchPack(target, url, "", -1);
            return "Inventory icons installed in assets/" + InventoryIconPack.FILE_NAME + ".";
        }

        String listUrl = cfg.get(Options.ASSETS_ICON_PACK_LIST_URL).trim();
        IconPackManifest.Offer offer = null;
        IOException listFailure = null;
        if (!listUrl.isEmpty()) {
            try {
                offer = IconPackManifest.pick(IconPackManifest.fetch(http, listUrl),
                    installed == null ? null : installed.id, platform.minecraftVersion());
            } catch (IOException e) {
                listFailure = e;
            }
        }
        if (offer == null) {
            if (installed != null) {
                if (listFailure != null) {
                    throw new IOException("Could not look up the newest inventory icon pack: "
                        + listFailure.getMessage(), listFailure);
                }
                return "The inventory icon pack is up to date (" + installed.describe() + ").";
            }
            if (listFailure != null) {
                logger.warn("Could not read the inventory icon pack list (" + listFailure.getMessage()
                    + "); installing the pack this DiscordSync was released with.");
            }
            fetchPack(target, Options.BUILT_IN_ICON_PACK_URL, "", -1);
            return "Inventory icons installed in assets/" + InventoryIconPack.FILE_NAME + ".";
        }
        if (installed != null && offer.revision <= installed.revision) {
            return "The inventory icon pack is up to date (" + installed.describe() + ").";
        }
        fetchPack(target, offer.url, offer.sha256, offer.size);
        String what = offer.name + ", revision " + offer.revision;
        return (installed == null ? "Inventory icons installed: " + what + "."
            : "Inventory icons updated to " + what + " (it was revision " + installed.revision + "). The old pack is "
            + "kept as assets/" + InventoryIconPack.PREVIOUS_NAME + ".")
            + (offer.notes.isEmpty() ? "" : " " + offer.notes);
    }

    private void fetchPack(Path target, String url, String sha256, long size) throws IOException {
        final boolean[] released = new boolean[1];
        try {
            InventoryIconPack.fetch(target, url, sha256, size, http, new Runnable() {
                @Override
                public void run() {
                    released[0] = true;
                    releaseSources();
                }
            });
        } catch (IOException | RuntimeException e) {
            if (released[0]) {
                refresh(); // the sources were closed for a replacement that did not happen
            }
            throw e;
        }
        installedPack = InventoryIconPack.readInstalled(target);
        recommendedUpdate = null;
        refresh();
    }

    /** Closes every pack so that a file one of them has open can be replaced; {@link #refresh()} opens them again. */
    private void releaseSources() {
        synchronized (this) {
            generation++;
            library = null;
        }
        closeSources();
    }

    private void checkForUpdate() {
        DiscordSyncConfig cfg = config.get();
        Path target = InventoryIconPack.locate(platform.dataDirectory());
        InventoryIconPack.Installed installed = InventoryIconPack.readInstalled(target);
        installedPack = installed;
        String listUrl = cfg.get(Options.ASSETS_ICON_PACK_LIST_URL).trim();
        if (!cfg.get(Options.ASSETS_CHECK_ICON_UPDATES) || listUrl.isEmpty() || installed == null || !isManaged(cfg)) {
            recommendedUpdate = null;
            return;
        }
        IconPackManifest.Offer offer;
        try {
            offer = IconPackManifest.pick(IconPackManifest.fetch(http, listUrl), installed.id, platform.minecraftVersion());
        } catch (IOException | RuntimeException e) {
            logger.debug("Could not check for a newer inventory icon pack: " + e.getMessage());
            return;
        }
        if (offer == null || offer.revision <= installed.revision) {
            recommendedUpdate = null;
            return;
        }
        IconPackUpdate update = new IconPackUpdate(offer.name, installed.revision, offer.revision, offer.notes);
        IconPackUpdate before = recommendedUpdate;
        recommendedUpdate = update;
        if (before == null || before.latestRevision() != update.latestRevision()) {
            logger.info(update.summary() + " Run /discord update-icons to install it, or click the button in "
                + "/discord config assets.");
        }
    }

    private synchronized void scheduleUpdateChecks() {
        if (updateChecksScheduled || worker.isShutdown()) {
            return;
        }
        updateChecksScheduled = true;
        worker.scheduleWithFixedDelay(new Runnable() {
            @Override
            public void run() {
                try {
                    checkForUpdate();
                } catch (RuntimeException e) {
                    logger.debug("The inventory icon update check failed: " + e); // must not end the schedule
                }
            }
        }, 30, UPDATE_CHECK_SECONDS, TimeUnit.SECONDS);
    }

    /** (Re)builds the library in the background. A refresh that is still running is superseded. */
    public void refresh() {
        final int mine;
        synchronized (this) {
            mine = ++generation;
            library = null;
        }
        DiscordSyncConfig cfg = config.get();
        if (!cfg.get(Options.ITEMS_ENABLED) || !cfg.get(Options.ITEMS_DISCORD_IMAGES)
            || !platform.itemSupport().isPresent()) {
            status = "not needed (item pictures are off)";
            closeSources();
            return;
        }
        status = "loading...";
        try {
            worker.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        build(mine);
                    } catch (RuntimeException | LinkageError e) {
                        // Never leave the status on "loading..." because of something unforeseen.
                        logger.error("Item pictures could not be set up", e);
                        status = "unavailable (" + e + ")";
                    }
                }
            });
        } catch (RuntimeException e) {
            status = "stopped";
        }
    }

    private void build(int mine) {
        DiscordSyncConfig cfg = config.get();
        List<ZipAssetSource> opened = new ArrayList<ZipAssetSource>();
        List<AssetSource> layers = new ArrayList<AssetSource>();
        Path dir = platform.dataDirectory();

        for (String entry : cfg.get(Options.ASSETS_PACKS)) {
            try {
                ZipAssetSource zip = new ZipAssetSource(dir.resolve(Paths.get(entry)));
                opened.add(zip);
                layers.add(zip);
            } catch (IOException | RuntimeException e) {
                logger.warn("Could not open the resource pack \"" + entry + "\" from assets.resource-packs: "
                    + e.getMessage());
            }
        }
        Path inventory = InventoryIconPack.locate(dir);
        installedPack = InventoryIconPack.readInstalled(inventory);
        if (Files.isRegularFile(inventory)) {
            try {
                ZipAssetSource zip = new ZipAssetSource(inventory);
                opened.add(zip);
                layers.add(zip);
            } catch (IOException | RuntimeException e) {
                logger.warn("Could not open the inventory icon pack: " + e.getMessage());
            }
        }
        Optional<AssetSource> mods = platform.modAssets();
        if (mods.isPresent()) {
            layers.add(mods.get());
        }
        String problem = null;
        if (cfg.get(Options.ASSETS_DOWNLOAD)) {
            try {
                Path jar = ClientJarDownloader.ensure(platform.minecraftVersion(), dir.resolve("assets"), http, logger);
                ZipAssetSource zip = new ZipAssetSource(jar);
                opened.add(zip);
                layers.add(zip);
            } catch (IOException | RuntimeException e) {
                problem = "Could not get the Minecraft " + platform.minecraftVersion() + " client from Mojang: "
                    + e.getMessage();
            }
        }

        TextureLibrary built = new TextureLibrary(new LayeredAssetSource(layers));
        String failure = null;
        try {
            built.font(); // fails when no pack at all provides the font
        } catch (IOException e) {
            built = null;
            failure = problem != null ? problem : e.getMessage();
        }

        synchronized (this) {
            if (mine != generation) { // a newer refresh took over while this one worked
                close(opened);
                return;
            }
            close(open);
            open.addAll(opened);
            library = built;
        }
        if (built == null) {
            String advice = cfg.get(Options.ASSETS_DOWNLOAD)
                ? "Check the server's internet access, or add a Minecraft client jar to assets.resource-packs."
                : "Set assets.download-client to true, or add a Minecraft client jar to assets.resource-packs.";
            logger.warn("Item pictures are unavailable: " + failure + " " + advice);
            status = "unavailable (" + failure + ")";
        } else {
            logger.info("Item pictures are ready.");
            scheduleUpdateChecks();
            status = "ready (" + opened.size() + " resource pack" + (opened.size() == 1 ? "" : "s")
                + (mods.isPresent() ? " + mod textures" : "") + ")";
        }
    }

    private synchronized void closeSources() {
        close(open);
    }

    private static void close(List<ZipAssetSource> sources) {
        for (ZipAssetSource source : sources) {
            try {
                source.close();
            } catch (IOException ignored) {
                // nothing useful to do
            }
        }
        sources.clear();
    }

    /** Stops background work and releases the files. */
    public void shutdown() {
        synchronized (this) {
            generation++;
            library = null;
            worker.shutdownNow();
            if (iconUpdate != null) {
                iconUpdate.cancel(false);
            }
        }
        try {
            // A build that is already running closes what it opened once it notices it was superseded; wait for it
            // (not holding the lock it needs) so that the files are released when this returns.
            worker.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        closeSources();
    }
}
