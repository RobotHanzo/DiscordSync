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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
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
    private final ExecutorService worker = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "DiscordSync-Assets");
            t.setDaemon(true);
            return t;
        }
    });

    private final List<ZipAssetSource> open = new ArrayList<ZipAssetSource>();
    private int generation;
    private CompletableFuture<Boolean> inventoryDownload;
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

    /** Installs the configured inventory icon pack and queues an asset refresh on success. */
    public synchronized CompletableFuture<Boolean> downloadInventoryIcons() {
        if (inventoryDownload != null && !inventoryDownload.isDone()) {
            return inventoryDownload;
        }
        CompletableFuture<Boolean> result = new CompletableFuture<Boolean>();
        inventoryDownload = result;
        String configuredUrl = config.get().get(Options.ASSETS_INVENTORY_ICONS_URL).trim();
        String url = configuredUrl.isEmpty() ? Options.ASSETS_INVENTORY_ICONS_URL.defaultValue() : configuredUrl;
        if (worker.isShutdown()) {
            result.completeExceptionally(new IOException("The item texture loader is stopped."));
            return result;
        }
        worker.execute(() -> {
            try {
                boolean installed = InventoryIconPack.install(InventoryIconPack.locate(platform.dataDirectory()), url, http);
                refresh();
                result.complete(installed);
            } catch (IOException | RuntimeException e) {
                result.completeExceptionally(e);
            }
        });
        return result;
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
            if (inventoryDownload != null) {
                inventoryDownload.cancel(false);
            }
        }
        closeSources();
    }
}
