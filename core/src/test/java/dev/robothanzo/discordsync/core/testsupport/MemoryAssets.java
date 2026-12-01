package dev.robothanzo.discordsync.core.testsupport;

import dev.robothanzo.discordsync.core.assets.AssetSource;
import dev.robothanzo.discordsync.core.image.ImageCodec;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** An in-memory resource pack for tests, with helpers that build small PNG textures and a synthetic font. */
public final class MemoryAssets implements AssetSource {

    public final Map<String, byte[]> files = new ConcurrentHashMap<String, byte[]>();

    @Override
    public Optional<byte[]> read(String path) {
        return Optional.ofNullable(files.get(path));
    }

    public MemoryAssets add(String path, byte[] data) {
        files.put(path, data);
        return this;
    }

    /** {@code location} as in {@code minecraft:items/apple}: a solid-color texture of the given size. */
    public MemoryAssets texture(String location, int width, int height, int argb) {
        int[] pixels = new int[width * height];
        java.util.Arrays.fill(pixels, argb);
        return pixels(location, width, height, pixels);
    }

    public MemoryAssets pixels(String location, int width, int height, int[] argb) {
        try {
            return add(dev.robothanzo.discordsync.core.render.TextureLibrary.pathOf(location),
                ImageCodec.encodePng(argb, width, height));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * A font sheet where every printable ASCII glyph is a solid block {@code 5 pixels wide} and 7 tall, so each such
     * character is 6 pixels wide (rightmost lit column 4, plus 2), and a space is 4.
     */
    public MemoryAssets font() {
        int[] sheet = new int[128 * 128];
        for (int c = 33; c < 127; c++) {
            int cellX = c % 16 * 8;
            int cellY = c / 16 * 8;
            for (int y = 0; y < 7; y++) {
                for (int x = 0; x < 5; x++) {
                    sheet[(cellY + y) * 128 + cellX + x] = 0xFFFFFFFF;
                }
            }
        }
        return pixels("minecraft:font/ascii", 128, 128, sheet);
    }
}
