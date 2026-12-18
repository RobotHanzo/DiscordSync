package dev.robothanzo.discordsync.core.assets;

import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;

/**
 * Assets that are on a class loader's class path. On a modded server that is every installed mod: mods ship their
 * textures next to their classes, so this is how modded items find their icons without any download.
 */
public final class ClassLoaderAssetSource implements AssetSource {

    private final ClassLoader loader;

    public ClassLoaderAssetSource(ClassLoader loader) {
        this.loader = loader;
    }

    @Override
    public Optional<byte[]> read(String path) {
        try (InputStream in = loader.getResourceAsStream(path)) {
            return in == null ? Optional.<byte[]>empty() : ZipAssetSource.Streams.readCapped(in, MAX_FILE_BYTES);
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    @Override
    public Optional<byte[]> read(String path, int limit) {
        try (InputStream in = loader.getResourceAsStream(path)) {
            return in == null ? Optional.<byte[]>empty() : Optional.of(ZipAssetSource.Streams.readPrefix(in, limit));
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }
}
