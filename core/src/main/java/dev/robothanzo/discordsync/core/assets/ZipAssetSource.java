package dev.robothanzo.discordsync.core.assets;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Assets inside a zip or jar: a resource pack, or the vanilla client jar. */
public final class ZipAssetSource implements AssetSource, Closeable {

    private final String label;
    private final ZipFile zip;

    public ZipAssetSource(Path file) throws IOException {
        this.label = file.getFileName().toString();
        this.zip = new ZipFile(file.toFile());
    }

    /** The file name, for log messages. */
    public String label() {
        return label;
    }

    @Override
    public Optional<byte[]> read(String path) {
        try {
            ZipEntry entry = zip.getEntry(path);
            if (entry == null || entry.isDirectory() || entry.getSize() > MAX_FILE_BYTES) {
                return Optional.empty();
            }
            try (InputStream in = zip.getInputStream(entry)) {
                return Streams.readCapped(in, MAX_FILE_BYTES);
            }
        } catch (IOException | IllegalStateException e) {
            // A corrupt entry or a pack that was closed underneath us is the same as "not in this pack".
            return Optional.empty();
        }
    }

    @Override
    public Optional<byte[]> read(String path, int limit) {
        try {
            ZipEntry entry = zip.getEntry(path);
            if (entry == null || entry.isDirectory()) {
                return Optional.empty();
            }
            try (InputStream in = zip.getInputStream(entry)) {
                return Optional.of(Streams.readPrefix(in, limit));
            }
        } catch (IOException | IllegalStateException e) {
            return Optional.empty();
        }
    }

    @Override
    public void close() throws IOException {
        zip.close();
    }

    /** Shared by the sources that read from an {@link InputStream}. */
    static final class Streams {
        private Streams() {
        }

        /** Reads the whole stream, or returns empty when it is longer than {@code max} bytes. */
        static Optional<byte[]> readCapped(InputStream in, int max) throws IOException {
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(max, 16 * 1024));
            byte[] chunk = new byte[8192];
            int total = 0;
            int n;
            while ((n = in.read(chunk)) > 0) {
                total += n;
                if (total > max) {
                    return Optional.empty();
                }
                out.write(chunk, 0, n);
            }
            return Optional.of(out.toByteArray());
        }

        /**
         * Reads the stream, but at most {@code max + 1} bytes (and {@code max} is at most {@link AssetSource#MAX_FILE_BYTES}):
         * the whole stream when it has {@code max} bytes or fewer, otherwise its first {@code max + 1}, which is enough
         * to tell that it is longer. The rest of a long stream (a zip bomb) is never inflated.
         */
        static byte[] readPrefix(InputStream in, int max) throws IOException {
            int wanted = Math.min(max, AssetSource.MAX_FILE_BYTES) + 1;
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(wanted, 16 * 1024));
            byte[] chunk = new byte[8192];
            int total = 0;
            while (total < wanted) {
                int n = in.read(chunk, 0, Math.min(chunk.length, wanted - total));
                if (n < 0) {
                    break;
                }
                out.write(chunk, 0, n);
                total += n;
            }
            return out.toByteArray();
        }
    }
}
