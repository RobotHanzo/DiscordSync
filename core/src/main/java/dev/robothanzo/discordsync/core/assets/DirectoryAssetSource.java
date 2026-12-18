package dev.robothanzo.discordsync.core.assets;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * A folder that holds resource domains directly, like the {@code assets} folder of a resource pack: the file
 * {@code <folder>/enhancedlootbags/textures/items/ae2.png} answers for {@code assets/enhancedlootbags/textures/items/ae2.png}.
 * That is how modpacks hand textures to the client without a resource pack (TX Loader's {@code config/txloader/load}).
 * Nothing outside the folder is ever read.
 */
public final class DirectoryAssetSource implements AssetSource {

    private static final String PREFIX = "assets/";

    private final Path root;

    public DirectoryAssetSource(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    @Override
    public Optional<byte[]> read(String path) {
        return read(path, MAX_FILE_BYTES, true);
    }

    @Override
    public Optional<byte[]> read(String path, int limit) {
        return read(path, limit, false);
    }

    private Optional<byte[]> read(String path, int limit, boolean refuseBigger) {
        if (!path.startsWith(PREFIX) || path.length() == PREFIX.length()) {
            return Optional.empty();
        }
        try {
            Path file = root.resolve(path.substring(PREFIX.length())).normalize();
            if (!file.startsWith(root) || !Files.isRegularFile(file)
                || refuseBigger && Files.size(file) > MAX_FILE_BYTES) {
                return Optional.empty();
            }
            try (InputStream in = Files.newInputStream(file)) {
                return refuseBigger ? ZipAssetSource.Streams.readCapped(in, MAX_FILE_BYTES)
                    : Optional.of(ZipAssetSource.Streams.readPrefix(in, limit));
            }
        } catch (IOException | RuntimeException e) {
            return Optional.empty(); // an unreadable file is the same as "not in this folder"
        }
    }
}
