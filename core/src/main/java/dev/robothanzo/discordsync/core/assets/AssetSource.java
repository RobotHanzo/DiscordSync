package dev.robothanzo.discordsync.core.assets;

import java.util.Arrays;
import java.util.Optional;

/**
 * Read access to a resource pack: the files a Minecraft client would load (textures, fonts, ...), addressed by their
 * path inside the pack, e.g. {@code assets/minecraft/textures/items/apple.png}.
 *
 * <p>Implementations must be safe to call from several threads and must never throw for a missing file.
 */
public interface AssetSource {

    /** Largest single file any source will hand out; a bigger one is treated as missing (zip-bomb guard). */
    int MAX_FILE_BYTES = 32 * 1024 * 1024;

    /** The bytes of the file at {@code path}, or empty when this source does not have it. */
    Optional<byte[]> read(String path);

    /**
     * Like {@link #read(String)}, for a caller that accepts only files of up to {@code limit} bytes (and so does not
     * want a bigger one read into memory): a file of more than {@code limit} bytes comes back as its first
     * {@code limit + 1} bytes, which is enough to tell that it is too long, and the rest of it is not read when the
     * source can avoid that. The size a file claims in its container is not trusted; only the bytes read count.
     * This default reads the whole file first and cuts it; the sources of this package do better.
     *
     * @param limit at most {@link #MAX_FILE_BYTES}
     */
    default Optional<byte[]> read(String path, int limit) {
        Optional<byte[]> all = read(path);
        if (!all.isPresent() || all.get().length <= limit) {
            return all;
        }
        return Optional.of(Arrays.copyOf(all.get(), limit + 1));
    }
}
