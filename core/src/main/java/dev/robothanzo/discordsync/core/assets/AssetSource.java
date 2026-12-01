package dev.robothanzo.discordsync.core.assets;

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
}
