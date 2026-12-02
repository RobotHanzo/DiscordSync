package dev.robothanzo.discordsync.core.item;

import dev.robothanzo.discordsync.core.assets.AssetManager;
import dev.robothanzo.discordsync.core.config.DiscordSyncConfig;
import dev.robothanzo.discordsync.core.config.Options;
import dev.robothanzo.discordsync.core.discord.OutgoingMessage;
import dev.robothanzo.discordsync.core.platform.ItemSupport;
import dev.robothanzo.discordsync.core.platform.PlatformLogger;
import dev.robothanzo.discordsync.core.render.TextureLibrary;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.function.Supplier;

/**
 * Turns shared items into pictures for Discord, off the server thread. A picture that cannot be made (textures not
 * downloaded yet, an item the renderer cannot draw) is never an error for the chat message: the future simply
 * completes with no images and the message goes out as plain text.
 */
public final class ItemImages {

    private static final int CACHE_SIZE = 64;
    private static final long WARN_INTERVAL_MILLIS = 5 * 60_000L;

    private final Supplier<DiscordSyncConfig> config;
    private final AssetManager assets;
    private final PlatformLogger logger;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "DiscordSync-Render");
            t.setDaemon(true);
            return t;
        }
    });
    private final Map<String, List<OutgoingMessage.Attachment>> cache =
        new LinkedHashMap<String, List<OutgoingMessage.Attachment>>(16, 0.75f, true);
    private TextureLibrary cachedLibrary;
    private volatile long lastWarn;

    public ItemImages(Supplier<DiscordSyncConfig> config, AssetManager assets, PlatformLogger logger) {
        this.config = config;
        this.assets = assets;
        this.logger = logger;
    }

    /** The pictures to attach for a shared item; completes with an empty list when there are none to attach. */
    public CompletableFuture<List<OutgoingMessage.Attachment>> render(final ItemSupport support,
                                                                       final ItemSnapshot item) {
        final DiscordSyncConfig cfg = config.get();
        final ItemRenderOptions options = new ItemRenderOptions(cfg.get(Options.ITEMS_ICON),
            cfg.get(Options.ITEMS_TOOLTIP), cfg.get(Options.ITEMS_COMBINE), cfg.get(Options.ITEMS_SHOW_MOD),
            cfg.get(Options.ITEMS_ICON_SCALE), cfg.get(Options.ITEMS_TOOLTIP_SCALE));
        if (!cfg.get(Options.ITEMS_DISCORD_IMAGES) || (!options.icon() && !options.tooltip())) {
            return done(Collections.<OutgoingMessage.Attachment>emptyList());
        }
        final String key = options + "\n" + item.cacheKey();
        final TextureLibrary library;
        synchronized (cache) {
            library = assets.library().orElse(null);
            if (library == null) {
                return done(Collections.<OutgoingMessage.Attachment>emptyList());
            }
            if (cachedLibrary != library) {
                cache.clear();
                cachedLibrary = library;
            }
            List<OutgoingMessage.Attachment> hit = cache.get(key);
            if (hit != null) {
                return done(hit);
            }
        }
        final CompletableFuture<List<OutgoingMessage.Attachment>> result =
            new CompletableFuture<List<OutgoingMessage.Attachment>>();
        try {
            worker.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        List<OutgoingMessage.Attachment> files = new ArrayList<OutgoingMessage.Attachment>();
                        for (RenderedImage image : support.renderer().render(item, library, options)) {
                            files.add(new OutgoingMessage.Attachment(image.fileName(), image.png()));
                        }
                        synchronized (cache) {
                            if (cachedLibrary == library) {
                                cache.put(key, files);
                                if (cache.size() > CACHE_SIZE) {
                                    cache.remove(cache.keySet().iterator().next());
                                }
                            }
                        }
                        result.complete(files);
                    } catch (Exception | LinkageError e) {
                        warnThrottled("Could not draw " + item.id() + " for Discord: " + e);
                        result.complete(Collections.<OutgoingMessage.Attachment>emptyList());
                    }
                }
            });
        } catch (RuntimeException e) {
            result.complete(Collections.<OutgoingMessage.Attachment>emptyList()); // shutting down
        }
        return result;
    }

    private void warnThrottled(String message) {
        long now = System.currentTimeMillis();
        if (now - lastWarn > WARN_INTERVAL_MILLIS) {
            lastWarn = now;
            logger.warn(message);
        } else {
            logger.debug(message);
        }
    }

    private static CompletableFuture<List<OutgoingMessage.Attachment>> done(List<OutgoingMessage.Attachment> files) {
        return CompletableFuture.completedFuture(files);
    }

    public void shutdown() {
        worker.shutdownNow();
    }
}
