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

    /**
     * Draws a texture that no file of the pack provides, out of other textures of the same pack. The library asks it
     * for a name only after the pack turned out not to have a file for it, so a file always wins over a drawing.
     */
    public interface Synthesizer {
        /**
         * @param location a texture name in the form {@code domain:path}
         * @param library  the library to take the textures from; it is the one that asked
         * @return the picture, or empty when this does not know the name or cannot draw it (then the texture is
         *     missing, exactly as when nothing provides it)
         */
        Optional<Texture> synthesize(String location, TextureLibrary library);
    }

    private static final int MAX_CACHED = 1024;
    private static final long MAX_PIXELS = 4096L * 4096L;

    private final AssetSource source;
    private final Synthesizer synthesizer;
    private final Map<String, Optional<Texture>> cache = new LinkedHashMap<String, Optional<Texture>>(64, 0.75f, true);
    private final boolean capturesFirst;
    private MinecraftFont font;

    public TextureLibrary(AssetSource source) {
        this(source, null);
    }

    /** @param synthesizer what draws the textures that the pack has no file for, or {@code null} for none */
    public TextureLibrary(AssetSource source, Synthesizer synthesizer) {
        this(source, synthesizer, false);
    }

    /**
     * @param synthesizer   what draws the textures that the pack has no file for, or {@code null} for none
     * @param capturesFirst whether the captured picture of an item is to be shown rather than one drawn from textures
     *                      (see {@link #capturesFirst()})
     */
    public TextureLibrary(AssetSource source, Synthesizer synthesizer, boolean capturesFirst) {
        this.source = source;
        this.synthesizer = synthesizer;
        this.capturesFirst = capturesFirst;
    }

    /**
     * Whether the installed inventory icon pack holds only the pictures that cannot be drawn to match the game, so that
     * its picture of an item wins over one drawn from textures.
     */
    public boolean capturesFirst() {
        return capturesFirst;
    }

    /** The raw bytes of a file in the pack, e.g. {@code assets/minecraft/font/glyph_sizes.bin}. */
    public Optional<byte[]> file(String path) {
        return source.read(path);
    }

    /**
     * {@link #file(String)} for a file that must not be bigger than {@code limit} bytes: a bigger one comes back as its
     * first {@code limit + 1} bytes only (see {@link AssetSource#read(String, int)}), so it is never read whole.
     */
    public Optional<byte[]> file(String path, int limit) {
        return source.read(path, limit);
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
            return synthesize(location, columns, rows);
        }
        try {
            ImageCodec.Pixels pixels = ImageCodec.decode(bytes.get(), 0, MAX_PIXELS);
            int w = pixels.width();
            int h = pixels.height();
            // An animated sheet of tiles is a strip of square frames: the tiles are cut out of the first one.
            if (columns == rows && columns > 1 && h > w && h % w == 0) {
                h = w;
            }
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

    /** A whole texture (not a tile of a sheet) that the synthesizer can draw; a failure there is a missing texture. */
    private Optional<Texture> synthesize(String location, int columns, int rows) {
        if (synthesizer == null || columns != 1 || rows != 1) {
            return Optional.empty();
        }
        try {
            Optional<Texture> drawn = synthesizer.synthesize(location, this);
            return drawn == null ? Optional.<Texture>empty() : drawn;
        } catch (RuntimeException | LinkageError e) {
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
