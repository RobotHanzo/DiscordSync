package dev.robothanzo.discordsync.core.assets;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.robothanzo.discordsync.core.http.HttpTransport;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Enumeration;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

/**
 * Installs a standalone pack of captured inventory icons and tells which revision of which pack is installed.
 *
 * <p>A pack made for this version of DiscordSync carries {@value #METADATA} at the root of the ZIP:
 * {@code {"id": "gtnh-2.9.2", "name": "GT New Horizons 2.9.2", "revision": 2}}. A pack from before that file existed
 * counts as revision 1 of a pack whose id is not known.
 */
final class InventoryIconPack {

    static final String FILE_NAME = "inventory-icons.zip";
    /** The pack that an update replaced, kept so that a bad update can be undone by moving it back. */
    static final String PREVIOUS_NAME = FILE_NAME + ".previous";
    static final String METADATA = "discordsync-pack.json";
    private static final String ICON_PREFIX = "assets/discordsync/textures/inventory/";
    private static final long MAX_DOWNLOAD_BYTES = 128L * 1024 * 1024;
    private static final long MAX_METADATA_BYTES = 16L * 1024;
    private static final ObjectMapper JSON = new ObjectMapper();

    /** Which pack is installed. */
    static final class Installed {
        /** {@code null} for a pack that does not say. */
        final String id;
        final String name;
        final int revision;

        Installed(String id, String name, int revision) {
            this.id = id;
            this.name = name;
            this.revision = revision;
        }

        /** For messages: {@code GT New Horizons 2.9.2, revision 2}. */
        String describe() {
            return (name.isEmpty() ? "inventory icon pack" : name) + ", revision " + revision;
        }
    }

    /** What an install tells whoever is waiting for it; every call is made on the thread that installs. */
    interface Progress {
        /** Nothing is told. */
        Progress NONE = new Progress() {
            @Override
            public void downloading(long downloaded, long total) {
            }

            @Override
            public void verifying() {
            }

            @Override
            public void installing() {
            }
        };

        /** @param total the size the server announced, or a negative number when it did not say */
        void downloading(long downloaded, long total);

        /** The whole pack arrived and is being checked. */
        void verifying();

        /** The pack is good and is being put in place. */
        void installing();
    }

    private InventoryIconPack() {
    }

    static Path locate(Path dataDirectory) {
        return dataDirectory.resolve("assets").resolve(FILE_NAME);
    }

    /** What is installed at {@code target}, or {@code null} when there is no readable pack. */
    static Installed readInstalled(Path target) {
        if (!Files.isRegularFile(target)) {
            return null;
        }
        try (ZipFile zip = new ZipFile(target.toFile())) {
            ZipEntry entry = zip.getEntry(METADATA);
            if (entry == null || entry.isDirectory() || entry.getSize() > MAX_METADATA_BYTES) {
                return new Installed(null, "", 1);
            }
            try (InputStream in = zip.getInputStream(entry)) {
                JsonNode root = JSON.readTree(in);
                JsonNode id = root == null ? null : root.get("id");
                JsonNode name = root == null ? null : root.get("name");
                JsonNode revision = root == null ? null : root.get("revision");
                return new Installed(
                    id != null && id.isTextual() && IconPackManifest.SAFE_ID.matcher(id.asText()).matches()
                        ? id.asText() : null,
                    name != null && name.isTextual() ? name.asText().trim() : "",
                    revision != null && revision.canConvertToInt() && revision.asInt() >= 1 ? revision.asInt() : 1);
            } catch (IOException | RuntimeException e) {
                return new Installed(null, "", 1); // a pack whose metadata is unreadable still works as a pack
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /**
     * Downloads a pack, checks it and puts it at {@code target}, replacing a pack that is already there. Nothing
     * changes unless the whole download is a valid pack; the replaced pack is kept as {@link #PREVIOUS_NAME}.
     *
     * @param sha256        the checksum the download must have, or empty to accept any
     * @param size          the size the download must have, or a negative number to accept any
     * @param releaseTarget called just before an installed pack is replaced, so the caller can close what has it
     *                      open (a file in use cannot be replaced on Windows)
     * @param progress      told how the download comes along and when it moves on to checking and installing
     */
    static void fetch(Path target, String url, String sha256, long size, HttpTransport http, Runnable releaseTarget,
                      final Progress progress) throws IOException {
        validateUrl(url);
        Files.createDirectories(target.getParent());
        Path partial = Files.createTempFile(target.getParent(), FILE_NAME + "-", ".part");
        try {
            int status = http.download(url, partial, MAX_DOWNLOAD_BYTES, new HttpTransport.DownloadProgress() {
                @Override
                public void onProgress(long downloaded, long total) {
                    progress.downloading(downloaded, total);
                }
            });
            if (status != 200) {
                throw new IOException("The download server returned HTTP " + status + ".");
            }
            progress.verifying();
            if (size >= 0 && Files.size(partial) != size) {
                throw new IOException("The downloaded pack is not the size the pack list gives; try again later.");
            }
            if (!sha256.isEmpty() && !sha256.equalsIgnoreCase(sha256(partial))) {
                throw new IOException("The downloaded pack does not match the checksum the pack list gives; "
                    + "nothing was changed.");
            }
            validate(partial);
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedIOException("The inventory icon download was interrupted.");
            }
            progress.installing();
            replace(target, partial, releaseTarget);
        } finally {
            Files.deleteIfExists(partial);
        }
    }

    private static void replace(Path target, Path partial, Runnable releaseTarget) throws IOException {
        if (!Files.exists(target)) {
            Files.move(partial, target);
            return;
        }
        if (!Files.isRegularFile(target)) {
            throw new IOException("Move the existing assets/" + FILE_NAME + " out of the way and try again.");
        }
        releaseTarget.run();
        Path previous = target.resolveSibling(PREVIOUS_NAME);
        Files.move(target, previous, StandardCopyOption.REPLACE_EXISTING);
        try {
            Files.move(partial, target);
        } catch (IOException | RuntimeException e) {
            try {
                Files.move(previous, target, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException restoreFailure) {
                e.addSuppressed(restoreFailure);
            }
            throw e;
        }
    }

    private static String sha256(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[64 * 1024];
            for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) {
                digest.update(buffer, 0, read);
            }
            StringBuilder hex = new StringBuilder();
            for (byte b : digest.digest()) {
                hex.append(String.format(Locale.ROOT, "%02x", b & 0xFF));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static void validateUrl(String url) throws IOException {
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
