package dev.robothanzo.discordsync.core.assets;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.robothanzo.discordsync.core.http.HttpTransport;
import dev.robothanzo.discordsync.core.item.InventoryRecipes;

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
 *
 * <p>A slim pack (format 2) also says {@code "format": 2} there and carries {@value #RECIPES_ENTRY}: it leaves out the
 * pictures that DiscordSync can draw at run time, and the recipes tell how to draw the ones that need more than the
 * item's own data. Format 3 is the same for a pack that leaves out more. Versions that predate pack formats refuse a ZIP with that file (they accept no other asset than
 * inventory PNGs), so even a direct link to a slim pack cannot give them a pack with holes.
 */
final class InventoryIconPack {

    static final String FILE_NAME = "inventory-icons.zip";
    /** The pack that an update replaced, kept so that a bad update can be undone by moving it back. */
    static final String PREVIOUS_NAME = FILE_NAME + ".previous";
    static final String METADATA = "discordsync-pack.json";
    /**
     * From this format on, a slim pack keeps only the pictures that cannot be drawn to match the game (up to 2 it also
     * kept ones that could), so its picture of an item is shown rather than one drawn from textures.
     */
    static final int ONLY_UNDRAWABLE_FORMAT = 3;
    /**
     * The newest pack format this version understands. Format 1 is a pack of captured PNGs; format 2 is a slim pack that
     * relies on DiscordSync drawing the omitted pictures at run time and may carry {@value #RECIPES_ENTRY}; format 3 is
     * a slim pack that also leaves out what takes the models added since (chests, round microblocks and the like). Raise it
     * only together with the code that makes the new format work, and list packs of that format in the pack list's
     * {@code "packs2"} array (see {@link IconPackManifest}).
     *
     * <p>The number protects a version only from what it has never heard of, not from a pack that omits more than that
     * version can draw: what a slim pack leaves out is worked out against one build of the renderer. So whenever a
     * pack omits something that an earlier build that already understands this format cannot draw (a new kind of
     * recipe, a new model or mod special case), publish that pack with the next {@code "format"} number, and raise
     * this one together with the code that can draw it. Reusing a format number for a slimmer pack would show blank
     * icons on the builds that stop short of it.
     */
    static final int SUPPORTED_FORMAT = 3;
    /** What a {@code "format"} that is not a positive whole number counts as: newer than any version understands. */
    static final int FORMAT_UNREADABLE = Integer.MAX_VALUE;

    /**
     * Whether a {@code "format"} value, of a pack's metadata or of its entry in a pack list, is a pack format: a whole
     * number from 1 up that fits an int. {@code "3"}, {@code 3.0}, {@code 99999999999}, {@code 0}, {@code -1},
     * {@code true} and {@code null} are not, and a pack that has one of those is refused, not taken for format 1.
     */
    static boolean isPackFormat(JsonNode format) {
        return format.isIntegralNumber() && format.canConvertToInt() && format.asInt() >= 1;
    }
    /** How to draw what a slim pack leaves out: tab separated {@code registry, meta, nbtKey, spec}, {@code #} comments. */
    static final String RECIPES_ENTRY = InventoryRecipes.ENTRY;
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
        /**
         * The pack format the pack says it has; 1 when it does not say; {@link #FORMAT_UNREADABLE} (more than any version
         * understands) when it says something that is not a positive whole number, since a pack that names a format
         * this version cannot read must not be taken for format 1 (the pack list parser refuses such an entry too).
         */
        final int format;

        Installed(String id, String name, int revision, int format) {
            this.id = id;
            this.name = name;
            this.revision = revision;
            this.format = format;
        }

        /** For messages: {@code GT New Horizons 2.9.2, revision 2}. */
        String describe() {
            return (name.isEmpty() ? "inventory icon pack" : name) + ", revision " + revision;
        }

        /** For messages: {@code pack format 3}. */
        String describeFormat() {
            return format == FORMAT_UNREADABLE ? "a pack format this version cannot read" : "pack format " + format;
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
                return new Installed(null, "", 1, 1);
            }
            try (InputStream in = zip.getInputStream(entry)) {
                // by the bytes that really come out, not by the size the ZIP says the entry has
                byte[] bytes = ZipAssetSource.Streams.readPrefix(in, (int) MAX_METADATA_BYTES);
                if (bytes.length > MAX_METADATA_BYTES) {
                    return new Installed(null, "", 1, 1);
                }
                JsonNode root = JSON.readTree(bytes);
                JsonNode id = root == null ? null : root.get("id");
                JsonNode name = root == null ? null : root.get("name");
                JsonNode revision = root == null ? null : root.get("revision");
                JsonNode format = root == null ? null : root.get("format");
                return new Installed(
                    id != null && id.isTextual() && IconPackManifest.SAFE_ID.matcher(id.asText()).matches()
                        ? id.asText() : null,
                    name != null && name.isTextual() ? name.asText().trim() : "",
                    revision != null && revision.canConvertToInt() && revision.asInt() >= 1 ? revision.asInt() : 1,
                    format == null ? 1 : isPackFormat(format) ? format.asInt() : FORMAT_UNREADABLE);
            } catch (IOException | RuntimeException e) {
                return new Installed(null, "", 1, 1); // a pack whose metadata is unreadable still works as a pack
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
            checkFormat(partial);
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

    /** A pack made for a newer DiscordSync is refused whatever the pack list said about it. */
    private static void checkFormat(Path path) throws IOException {
        Installed pack = readInstalled(path);
        if (pack != null && pack.format > SUPPORTED_FORMAT) {
            throw new IOException("This inventory icon pack needs a newer DiscordSync (" + pack.describeFormat()
                + "; this version understands up to " + SUPPORTED_FORMAT + "); nothing was changed.");
        }
    }

    /** How many bytes an entry really has, up to one more than the recipes file may have (a ZIP can lie about its sizes). */
    private static int actualSize(ZipFile zip, ZipEntry entry) throws IOException {
        try (InputStream in = zip.getInputStream(entry)) {
            return ZipAssetSource.Streams.readPrefix(in, InventoryRecipes.MAX_ENTRY_BYTES).length;
        }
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
                if (name.equals(RECIPES_ENTRY)) {
                    if (entry.getSize() <= 0 || entry.getSize() > InventoryRecipes.MAX_ENTRY_BYTES
                        || actualSize(zip, entry) > InventoryRecipes.MAX_ENTRY_BYTES) {
                        throw new IOException("The ZIP's icon recipes file is empty or larger than "
                            + InventoryRecipes.MAX_ENTRY_BYTES / (1024 * 1024) + " MiB.");
                    }
                    continue; // not an icon: does not count as one either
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
