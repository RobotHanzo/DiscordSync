package dev.robothanzo.discordsync.core.assets;

import dev.robothanzo.discordsync.core.config.DiscordSyncConfig;
import dev.robothanzo.discordsync.core.config.Options;
import dev.robothanzo.discordsync.core.http.HttpTransport;
import dev.robothanzo.discordsync.core.item.InventoryRecipes;
import dev.robothanzo.discordsync.core.platform.Platform;
import dev.robothanzo.discordsync.core.platform.PlatformLogger;
import dev.robothanzo.discordsync.core.render.TextureLibrary;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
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
    /** Who is following the update that is running, and the last thing they were told (both guarded by this). */
    private final List<Consumer<String>> iconProgressListeners = new ArrayList<Consumer<String>>();
    private String lastIconProgress = "";
    private volatile Consumer<IconPackUpdate> iconUpdateFound;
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

    /** {@link #updateInventoryIcons(Consumer)} for a caller that does not follow the progress. */
    public CompletableFuture<String> updateInventoryIcons() {
        return updateInventoryIcons(null);
    }

    /**
     * Installs the inventory icon pack, or brings the installed one up to date, and queues an asset refresh. The
     * result is a sentence for the admin: what was installed, or that nothing newer exists.
     *
     * <p>{@code progress} is given a short line for each step on the way (what is being downloaded, how far it has
     * come, that it is being checked and installed), from the thread that does the work, and never after the result.
     * An admin who asks while an update is already running follows that one: it is not started twice.
     *
     * @param progress where to tell the progress, or {@code null}
     */
    public CompletableFuture<String> updateInventoryIcons(final Consumer<String> progress) {
        final CompletableFuture<String> result;
        final String running;
        synchronized (this) {
            if (iconUpdate != null && !iconUpdate.isDone()) {
                if (progress != null) {
                    iconProgressListeners.add(progress);
                }
                result = iconUpdate;
                running = lastIconProgress;
            } else {
                result = new CompletableFuture<String>();
                iconUpdate = result;
                iconProgressListeners.clear();
                lastIconProgress = "";
                if (progress != null) {
                    iconProgressListeners.add(progress);
                }
                if (worker.isShutdown()) {
                    result.completeExceptionally(new IOException("The item texture loader is stopped."));
                    return result;
                }
                worker.execute(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            String message = installOrUpdate();
                            stopFollowingUpdate();
                            result.complete(message);
                        } catch (IOException | RuntimeException e) {
                            stopFollowingUpdate();
                            result.completeExceptionally(e);
                        }
                    }
                });
                return result;
            }
        }
        if (progress != null) {
            tell(progress, "An update is already running" + (running.isEmpty() ? "." : ": " + running));
        }
        return result;
    }

    private synchronized void stopFollowingUpdate() {
        iconProgressListeners.clear();
    }

    /** Tells everyone following the running update what it is doing now. */
    private void say(String line) {
        List<Consumer<String>> listeners;
        synchronized (this) {
            lastIconProgress = line;
            listeners = new ArrayList<Consumer<String>>(iconProgressListeners);
        }
        for (Consumer<String> listener : listeners) {
            tell(listener, line);
        }
    }

    /** A listener that fails must not stop the install it is watching. */
    private void tell(Consumer<String> listener, String line) {
        try {
            listener.accept(line);
        } catch (RuntimeException e) {
            logger.debug("A listener of the inventory icon update failed: " + e);
        }
    }

    /**
     * Calls {@code listener} whenever a check finds a revision newer than the installed pack that it did not know
     * about before (not on every check that finds it again), from the thread that checked.
     */
    public void whenInventoryIconUpdateFound(Consumer<IconPackUpdate> listener) {
        this.iconUpdateFound = listener;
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
            fetchPack(target, url, "", -1, "the inventory icon pack");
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
            fetchPack(target, Options.BUILT_IN_ICON_PACK_URL, "", -1, "the inventory icon pack");
            return "Inventory icons installed in assets/" + InventoryIconPack.FILE_NAME + ".";
        }
        if (installed != null && offer.revision <= installed.revision) {
            return "The inventory icon pack is up to date (" + installed.describe() + ").";
        }
        String what = offer.name + ", revision " + offer.revision;
        fetchPack(target, offer.url, offer.sha256, offer.size, what);
        return (installed == null ? "Inventory icons installed: " + what + "."
            : "Inventory icons updated to " + what + " (it was revision " + installed.revision + "). The old pack is "
            + "kept as assets/" + InventoryIconPack.PREVIOUS_NAME + ".")
            + (offer.notes.isEmpty() ? "" : " " + offer.notes);
    }

    private void fetchPack(Path target, String url, String sha256, long size, String what) throws IOException {
        say("Downloading " + what + (size > 0 ? " (" + megabytes(size) + ")" : "") + "...");
        final boolean[] released = new boolean[1];
        try {
            InventoryIconPack.fetch(target, url, sha256, size, http, new Runnable() {
                @Override
                public void run() {
                    released[0] = true;
                    releaseSources();
                }
            }, new DownloadReport(size));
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

    private static String megabytes(long bytes) {
        return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    /**
     * Turns what an install reports into the few lines an admin should see: every quarter of the download (every
     * 10 MB when nobody knows how big it is), then the checking and the installing.
     */
    private final class DownloadReport implements InventoryIconPack.Progress {
        private static final long UNKNOWN_SIZE_STEP = 10L * 1024 * 1024;
        private final long expected;
        private int reportedPercent;
        private long reportedSteps;

        DownloadReport(long expected) {
            this.expected = expected;
        }

        @Override
        public void downloading(long downloaded, long total) {
            long all = total > 0 ? total : expected;
            if (all > 0) {
                int percent = (int) Math.min(100, downloaded * 100 / all) / 25 * 25;
                if (percent > reportedPercent && percent < 100) {
                    reportedPercent = percent;
                    say("Downloading... " + percent + "% (" + megabytes(downloaded) + " of " + megabytes(all) + ")");
                }
            } else if (downloaded / UNKNOWN_SIZE_STEP > reportedSteps) {
                reportedSteps = downloaded / UNKNOWN_SIZE_STEP;
                say("Downloading... " + megabytes(downloaded) + " so far");
            }
        }

        @Override
        public void verifying() {
            say("Download finished, checking it...");
        }

        @Override
        public void installing() {
            say("Installing it and reloading the item textures...");
        }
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
            Consumer<IconPackUpdate> found = iconUpdateFound;
            if (found != null) {
                try {
                    found.accept(update);
                } catch (RuntimeException e) {
                    logger.debug("Telling admins about the newer inventory icon pack failed: " + e);
                }
            }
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
        InventoryIconPack.Installed pack = InventoryIconPack.readInstalled(inventory);
        installedPack = pack;
        if (pack != null && pack.format > InventoryIconPack.SUPPORTED_FORMAT) {
            logger.warn("The installed inventory icon pack (" + pack.describe() + ") is in " + pack.describeFormat()
                + " but this DiscordSync understands up to format " + InventoryIconPack.SUPPORTED_FORMAT
                + ": the icons it leaves out will be missing. Update DiscordSync, or move the pack out of the assets "
                + "folder and run /discord update-icons.");
        }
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

        // A new library draws from the recipes of the pack as it is now: a replaced pack never keeps old recipes.
        TextureLibrary built = new TextureLibrary(platform.withGeneratedAssets(new LayeredAssetSource(layers)),
            new InventoryRecipes(logger), pack != null && pack.format >= InventoryIconPack.ONLY_UNDRAWABLE_FORMAT);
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
