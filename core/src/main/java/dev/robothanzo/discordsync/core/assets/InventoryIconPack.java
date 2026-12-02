package dev.robothanzo.discordsync.core.assets;

import dev.robothanzo.discordsync.core.http.HttpTransport;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

/** Installs a standalone pack of captured inventory icons without replacing an existing pack. */
final class InventoryIconPack {

    private static final String FILE_NAME = "inventory-icons.zip";
    private static final String ICON_PREFIX = "assets/discordsync/textures/inventory/";
    private static final long MAX_DOWNLOAD_BYTES = 128L * 1024 * 1024;

    private InventoryIconPack() {
    }

    static Path locate(Path dataDirectory) {
        return dataDirectory.resolve("assets").resolve(FILE_NAME);
    }

    /** Returns true if downloaded, false if a pack was already installed. */
    static boolean install(Path target, String url, HttpTransport http) throws IOException {
        if (Files.exists(target)) {
            if (Files.isRegularFile(target)) {
                try {
                    validate(target);
                    return false;
                } catch (IOException e) {
                    throw new IOException("Move the existing assets/" + FILE_NAME + " out of the way and try again.", e);
                }
            }
            throw new IOException("Move the existing assets/" + FILE_NAME + " out of the way and try again.");
        }

        validateUrl(url);
        Files.createDirectories(target.getParent());
        Path partial = Files.createTempFile(target.getParent(), FILE_NAME + "-", ".part");
        try {
            int status = http.download(url, partial, MAX_DOWNLOAD_BYTES);
            if (status != 200) {
                throw new IOException("The download server returned HTTP " + status + ".");
            }
            validate(partial);
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedIOException("The inventory icon download was interrupted.");
            }
            Files.move(partial, target);
            return true;
        } finally {
            Files.deleteIfExists(partial);
        }
    }

    private static void validateUrl(String url) throws IOException {
        if (url.isEmpty()) {
            throw new IOException("Set assets.inventory-icons-url to the ZIP download URL in /discord config assets.");
        }
        try {
            URI uri = new URI(url);
            if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null) {
                return;
            }
        } catch (URISyntaxException ignored) {
            // Report the setting without printing the URL.
        }
        throw new IOException("Set assets.inventory-icons-url to a valid HTTPS download URL.");
    }

    private static void validate(Path path) throws IOException {
        try (ZipFile zip = new ZipFile(path.toFile())) {
            boolean found = false;
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory() || !name.startsWith("assets/")) {
                    continue;
                }
                if (!name.startsWith(ICON_PREFIX) || !name.endsWith(".png")
                    || entry.getSize() <= 0 || entry.getSize() > AssetSource.MAX_FILE_BYTES) {
                    throw new IOException("The ZIP contains assets other than valid captured inventory icons.");
                }
                found = true;
            }
            if (!found) {
                throw new IOException("The ZIP contains no captured inventory icons.");
            }
        } catch (ZipException e) {
            throw new IOException("The inventory icon pack is not a readable ZIP.", e);
        }
    }
}
