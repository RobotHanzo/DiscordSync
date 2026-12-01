package dev.robothanzo.discordsync.core.image;

import dev.robothanzo.discordsync.core.config.DiscordSyncConfig;
import dev.robothanzo.discordsync.core.config.ImageFit;
import dev.robothanzo.discordsync.core.config.Options;
import dev.robothanzo.discordsync.core.http.HttpTransport;
import dev.robothanzo.discordsync.core.platform.MapSupport;
import dev.robothanzo.discordsync.core.platform.Platform;
import dev.robothanzo.discordsync.core.platform.PlatformPlayer;
import dev.robothanzo.discordsync.core.text.McColor;
import dev.robothanzo.discordsync.core.text.McText;
import dev.robothanzo.discordsync.core.text.TextUtil;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Lets players see images posted in Discord on an in-game map.
 *
 * <p>Nothing is downloaded when an image is posted. The chat only gets a short id for it; when a player asks for the
 * map (a click on the [map] button, or {@code /discord map}) the picture is fetched, reduced to the map's colors on a
 * background thread, and handed to the platform on the server thread to become a real map item. Asking again for the
 * same picture re-uses the finished conversion and the existing map, so the world never fills up with copies.
 */
public final class ImageMaps {

    /** Attachments always live on Discord's CDN; nothing else is ever fetched. */
    private static final String[] TRUSTED_HOSTS = {"cdn.discordapp.com", "media.discordapp.net"};
    private static final int MAX_REMEMBERED = 256;
    private static final int MAX_CONVERTED = 24;
    /** Images are decoded no larger than about this many pixels per side; more is wasted on a 128 pixel map. */
    private static final int DECODE_SIDE = 2048;
    private static final long MAX_SOURCE_PIXELS = 120L * 1000 * 1000;

    /** An image somebody posted in Discord. */
    private static final class Ref {
        final String name;
        final String url;
        final long size;
        final String author;

        Ref(String name, String url, long size, String author) {
            this.name = name;
            this.url = url;
            this.size = size;
            this.author = author;
        }
    }

    /** A picture already reduced to map colors, and the map it became (so it is made only once). */
    private static final class Converted {
        final byte[] pixels;
        volatile int mapId = -1;

        Converted(byte[] pixels) {
            this.pixels = pixels;
        }
    }

    private final Platform platform;
    private final Supplier<DiscordSyncConfig> config;
    private final HttpTransport http;
    private final Clock clock;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "DiscordSync-Images");
            t.setDaemon(true);
            return t;
        }
    });
    private final Map<String, Ref> refs = new LinkedHashMap<String, Ref>(16, 0.75f, true);
    private final Map<String, Converted> converted = new LinkedHashMap<String, Converted>(16, 0.75f, true);
    private final Map<UUID, Long> lastRequest = new ConcurrentHashMap<UUID, Long>();
    private long counter;
    private String latest;

    public ImageMaps(Platform platform, Supplier<DiscordSyncConfig> config, HttpTransport http, Clock clock) {
        this.platform = platform;
        this.config = config;
        this.http = http;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ registry

    /** Whether this platform can show maps at all. */
    public boolean isAvailable() {
        return platform.mapSupport().isPresent() && config.get().get(Options.IMAGES_ENABLED);
    }

    /** Whether an image of this size and address is worth offering. */
    public boolean isOffered(String url, long size) {
        long max = config.get().get(Options.IMAGES_MAX_SIZE) * 1024L * 1024L;
        return isAvailable() && isTrusted(url) && (size < 0 || size <= max);
    }

    /**
     * Remembers an image and returns the short id to put in the chat button. Only the newest few hundred images are
     * remembered, so the memory use is bounded no matter how busy the channel is.
     */
    public String register(String name, String url, long size, String author) {
        // Both come from Discord users and end up in game chat and on an item: no formatting codes, no control characters.
        String safeName = TextUtil.toChatLine(name, 40);
        String safeAuthor = TextUtil.toChatLine(author, 32);
        synchronized (refs) {
            String id = Long.toString(++counter, 36);
            refs.put(id, new Ref(safeName.isEmpty() ? "image" : safeName, url, size, safeAuthor));
            latest = id;
            if (refs.size() > MAX_REMEMBERED) {
                refs.remove(refs.keySet().iterator().next());
            }
            return id;
        }
    }

    /** The id of the most recently registered image, or {@code null}. */
    public String latestId() {
        synchronized (refs) {
            return latest;
        }
    }

    // ------------------------------------------------------------------ requests

    /**
     * Gives the player a map of the image. Returns at once; {@code reply} is called (from any thread) with progress and
     * the outcome.
     *
     * @param id the id from {@link #register}, or {@code null} for the latest image
     */
    public void request(final PlatformPlayer player, String id, final Consumer<McText> reply) {
        final DiscordSyncConfig cfg = config.get();
        final Optional<MapSupport> support = platform.mapSupport();
        if (!support.isPresent()) {
            reply.accept(error("This server cannot show images on maps."));
            return;
        }
        if (!cfg.get(Options.IMAGES_ENABLED)) {
            reply.accept(error("Showing Discord images on maps is turned off on this server."));
            return;
        }
        final String wanted = id == null ? latestId() : id;
        final Ref ref;
        synchronized (refs) {
            ref = wanted == null ? null : refs.get(wanted);
        }
        if (ref == null) {
            reply.accept(error(wanted == null ? "No image has been posted in Discord since the server started."
                : "That image is not available any more (it is too old, or the server restarted)."));
            return;
        }
        if (!isTrusted(ref.url)) {
            reply.accept(error("That attachment is not hosted on Discord, so it will not be downloaded."));
            return;
        }
        long wait = cooldownLeft(player.uuid(), cfg.get(Options.IMAGES_COOLDOWN));
        if (wait > 0) {
            reply.accept(error("Please wait " + wait + " more second" + (wait == 1 ? "" : "s") + " before asking for another image."));
            return;
        }
        lastRequest.put(player.uuid(), clock.millis());
        if (lastRequest.size() > 2000) {
            lastRequest.clear(); // a cooldown is only a few seconds long; forgetting them all is harmless
        }
        reply.accept(McText.of("Fetching " + ref.name + "...").color(McColor.GRAY));

        final MapPalette palette = support.get().palette();
        final ImageFit fit = cfg.get(Options.IMAGES_FIT);
        final boolean dither = cfg.get(Options.IMAGES_DITHER);
        final long maxBytes = cfg.get(Options.IMAGES_MAX_SIZE) * 1024L * 1024L;
        final String key = ref.url + '|' + fit + '|' + dither;
        try {
            worker.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        final Converted pictures = convert(ref, key, palette, fit, dither, maxBytes);
                        platform.runOnServerThread(new Runnable() {
                            @Override
                            public void run() {
                                handOver(support.get(), player, ref, pictures, reply);
                            }
                        });
                    } catch (IOException | RuntimeException e) {
                        reply.accept(error("Could not load " + ref.name + ": " + e.getMessage()));
                    }
                }
            });
        } catch (RuntimeException e) {
            reply.accept(error("The server is shutting down."));
        }
    }

    /** Runs on the server thread. */
    private void handOver(MapSupport support, PlatformPlayer player, Ref ref, Converted pictures,
                          Consumer<McText> reply) {
        if (!platform.findPlayer(player.uuid()).isPresent()) {
            return; // left while the image was being prepared
        }
        int mapId = support.give(player, pictures.pixels, pictures.mapId, "Discord: " + ref.name,
            "Posted by " + ref.author);
        if (mapId < 0) {
            reply.accept(error("The server could not create another map; ask an admin (see the server log)."));
            return;
        }
        pictures.mapId = mapId;
        reply.accept(McText.of("✔ ").color(McColor.GREEN)
            .append(McText.of("Here is " + ref.name + " as a map. Hold it to look at it.").color(McColor.GREEN)));
    }

    private Converted convert(Ref ref, String key, MapPalette palette, ImageFit fit, boolean dither, long maxBytes)
        throws IOException {
        synchronized (converted) {
            Converted known = converted.get(key);
            if (known != null) {
                return known;
            }
        }
        if (ref.size > maxBytes) {
            throw new IOException("the file is larger than the " + (maxBytes / 1024 / 1024) + " MB limit");
        }
        HttpTransport.BinaryResponse response = http.get(ref.url, maxBytes);
        if (!response.isSuccess()) {
            throw new IOException("Discord answered HTTP " + response.status()
                + (response.status() == 403 || response.status() == 404 ? " (the link has probably expired)" : ""));
        }
        ImageCodec.Pixels image = ImageCodec.decode(response.body(), DECODE_SIDE, MAX_SOURCE_PIXELS);
        Converted result = new Converted(MapQuantizer.quantize(image, palette, fit, dither));
        synchronized (converted) {
            converted.put(key, result);
            if (converted.size() > MAX_CONVERTED) {
                converted.remove(converted.keySet().iterator().next());
            }
        }
        return result;
    }

    private long cooldownLeft(UUID player, int cooldownSeconds) {
        Long last = lastRequest.get(player);
        if (last == null || cooldownSeconds <= 0) {
            return 0;
        }
        long remaining = cooldownSeconds * 1000L - (clock.millis() - last);
        return remaining <= 0 ? 0 : (remaining + 999) / 1000;
    }

    /** Whether the URL is an https address on Discord's CDN. */
    static boolean isTrusted(String url) {
        URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException e) {
            return false;
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null) {
            return false;
        }
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        for (String trusted : TRUSTED_HOSTS) {
            if (host.equals(trusted)) {
                return true;
            }
        }
        return false;
    }

    private static McText error(String message) {
        return McText.of("✘ " + message).color(McColor.RED);
    }

    public void shutdown() {
        worker.shutdownNow();
    }
}
