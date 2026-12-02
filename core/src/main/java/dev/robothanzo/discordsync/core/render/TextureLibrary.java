package dev.robothanzo.discordsync.core.render;

import dev.robothanzo.discordsync.core.assets.AssetSource;
import dev.robothanzo.discordsync.core.image.ImageCodec;

import java.io.IOException;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Loads and caches the textures an {@link AssetSource} holds, and builds the game's bitmap font from them. Textures are
 * addressed as {@code domain:path} (for example {@code minecraft:items/apple} is
 * {@code assets/minecraft/textures/items/apple.png}).
 */
public final class TextureLibrary {

    private static final int MAX_CACHED = 1024;
    private static final long MAX_PIXELS = 4096L * 4096L;

    private final AssetSource source;
    private final Map<String, Optional<Texture>> cache = new LinkedHashMap<String, Optional<Texture>>(64, 0.75f, true);
    private MinecraftFont font;

    public TextureLibrary(AssetSource source) {
        this.source = source;
    }

    /** The raw bytes of a file in the pack, e.g. {@code assets/minecraft/font/glyph_sizes.bin}. */
    public Optional<byte[]> file(String path) {
        return source.read(path);
    }

    /**
     * The texture with that name. Animated textures (a tall strip of square frames) yield their first frame.
     */
    public Optional<Texture> texture(String location) {
        return texture(location, 1, 1, 0);
    }

    /** A tile from a sheet, or the ordinary texture when the sheet has a single tile. */
    public Optional<Texture> texture(String location, int columns, int rows, int tile) {
        boolean sheet = columns != 1 || rows != 1;
        String key = sheet ? location + '\0' + columns + 'x' + rows + '/' + tile : location;
        synchronized (cache) {
            Optional<Texture> known = cache.get(key);
            if (known != null) {
                return known;
            }
        }
        Optional<Texture> loaded = loadUncached(location, columns, rows, tile);
        synchronized (cache) {
            cache.put(key, loaded);
            if (cache.size() > MAX_CACHED) {
                Iterator<String> oldest = cache.keySet().iterator();
                oldest.next();
                oldest.remove();
            }
        }
        return loaded;
    }

    public boolean has(String location) {
        return texture(location).isPresent();
    }

    /** Like {@link #texture} but remembers nothing; for big textures the caller caches itself (font pages). */
    Optional<Texture> loadUncached(String location) {
        return loadUncached(location, 1, 1, 0);
    }

    private Optional<Texture> loadUncached(String location, int columns, int rows, int tile) {
        Optional<byte[]> bytes = source.read(pathOf(location));
        if (!bytes.isPresent()) {
            return Optional.empty();
        }
        try {
            ImageCodec.Pixels pixels = ImageCodec.decode(bytes.get(), 0, MAX_PIXELS);
            int w = pixels.width();
            int h = pixels.height();
            if (columns != 1 || rows != 1) {
                if (columns < 1 || rows < 1 || tile < 0 || tile / columns >= rows
                    || w % columns != 0 || h % rows != 0) {
                    return Optional.empty();
                }
                int width = w / columns;
                int height = h / rows;
                int x = (tile % columns) * width;
                int y = (tile / columns) * height;
                int[] cropped = new int[width * height];
                for (int row = 0; row < height; row++) {
                    System.arraycopy(pixels.argb(), (y + row) * w + x, cropped, row * width, width);
                }
                return Optional.of(new Texture(width, height, cropped));
            }
            if (h > w && h % w == 0) {
                // An animation strip: keep the first square frame.
                int[] frame = new int[w * w];
                System.arraycopy(pixels.argb(), 0, frame, 0, frame.length);
                return Optional.of(new Texture(w, w, frame));
            }
            return Optional.of(new Texture(w, h, pixels.argb()));
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    /** {@code minecraft:items/apple} to {@code assets/minecraft/textures/items/apple.png}. */
    public static String pathOf(String location) {
        int colon = location.indexOf(':');
        String domain = colon < 0 ? "minecraft" : location.substring(0, colon);
        String path = colon < 0 ? location : location.substring(colon + 1);
        return "assets/" + domain + "/textures/" + path + ".png";
    }

    /** The bitmap font of the pack. Throws when the pack has no font texture (nothing can be written without it). */
    public synchronized MinecraftFont font() throws IOException {
        if (font == null) {
            font = MinecraftFont.load(this);
        }
        return font;
    }
}
