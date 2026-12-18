package dev.robothanzo.discordsync.core.assets;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.robothanzo.discordsync.core.http.HttpTransport;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The list of inventory icon packs that can be installed, kept as one small JSON document that the maintainers of a
 * pack publish and update (for the packs of this project it lives in the repository, see {@code packs/}):
 *
 * <pre>
 * {"packs": [{"id": "gtnh-2.9.2", "name": "GT New Horizons 2.9.2", "minecraft": "1.7.10", "revision": 2,
 *             "url": "https://.../inventory-icons.zip", "sha256": "...", "size": 73449867,
 *             "notes": "What changed in this revision."}]}
 * </pre>
 *
 * A pack is identified by its {@code id}; each new upload of the same pack raises its {@code revision}. A server
 * recommends the update when the revision on offer is higher than the one installed (see {@link InventoryIconPack}).
 *
 * <h3>Pack formats</h3>
 *
 * A pack may say {@code "format": N} (default 1): the oldest pack format a DiscordSync has to understand to use it.
 * Format 1 is a pack of captured PNGs, which every version that reads this list can use. Format 2 is a slim pack that
 * leaves out the pictures DiscordSync can draw at run time (see {@link InventoryIconPack#SUPPORTED_FORMAT}); a version
 * that cannot draw them would show blank icons, so it must never be offered such a pack.
 *
 * <p>DiscordSync 0.4.5 and earlier ignore every field they do not know and, for an installed pack, take the highest
 * revision with the same id, so a {@code format} field cannot keep a slim pack away from them. They only read the
 * {@code "packs"} array, though. Packs of format 2 and up therefore live in a second array, {@code "packs2"}, that those
 * versions never look at (the maintainers' side of this is in {@code scripts/package-inventory-icons.py}):
 *
 * <pre>
 * {"packs":  [{... "id": "gtnh-2.9.2", "revision": 4 ...}],
 *  "packs2": [{... "id": "gtnh-2.9.2", "revision": 5, "format": 2 ...}]}
 * </pre>
 *
 * Both arrays describe the same packs: a slim pack continues the revisions of the pack it slims down, so a server with
 * revision 4 installed is told that revision 5 exists. A version that reads {@code "packs2"} also reads {@code format}
 * and ignores the packs it does not understand.
 */
final class IconPackManifest {

    static final long MAX_BYTES = 256L * 1024;
    /** The array of packs that every version that can read a pack list can use (format 1). */
    static final String PACKS = "packs";
    /** The array of packs that need a version that knows pack formats; versions before that never read it. */
    static final String PACKS2 = "packs2";
    static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");
    private static final Pattern SHA256 = Pattern.compile("[0-9a-fA-F]{64}");
    private static final ObjectMapper JSON = new ObjectMapper();

    /** One installable pack. */
    static final class Offer {
        final String id;
        final String name;
        /** The Minecraft version the pack is for; empty when it does not say. */
        final String minecraft;
        final int revision;
        final String url;
        /** Lowercase hex, or empty when the manifest does not list one. */
        final String sha256;
        /** The download size in bytes, or -1 when unknown. */
        final long size;
        final String notes;
        /** The pack format; 1 when the list does not say (see {@link InventoryIconPack#SUPPORTED_FORMAT}). */
        final int format;

        Offer(String id, String name, String minecraft, int revision, String url, String sha256, long size,
              String notes, int format) {
            this.id = id;
            this.name = name;
            this.minecraft = minecraft;
            this.revision = revision;
            this.url = url;
            this.sha256 = sha256;
            this.size = size;
            this.notes = notes;
            this.format = format;
        }
    }

    private IconPackManifest() {
    }

    static List<Offer> fetch(HttpTransport http, String url) throws IOException {
        HttpTransport.BinaryResponse response = http.get(url, MAX_BYTES);
        if (!response.isSuccess()) {
            throw new IOException("the pack list answered HTTP " + response.status());
        }
        return parse(response.body());
    }

    /**
     * Reads a manifest: the packs of {@code "packs"} followed by those of {@code "packs2"}. A pack that is malformed is
     * skipped rather than failing the whole list.
     */
    static List<Offer> parse(byte[] json) throws IOException {
        JsonNode root;
        try {
            root = JSON.readTree(json);
        } catch (IOException e) {
            throw new IOException("the pack list is not valid JSON", e);
        }
        JsonNode packs = root == null ? null : root.get(PACKS);
        if (packs == null || !packs.isArray()) {
            throw new IOException("the pack list has no \"packs\" array");
        }
        List<Offer> offers = new ArrayList<Offer>();
        collect(packs, offers);
        JsonNode newer = root.get(PACKS2); // optional; anything but an array is as good as absent
        if (newer != null && newer.isArray()) {
            collect(newer, offers);
        }
        return offers;
    }

    private static void collect(JsonNode packs, List<Offer> into) {
        for (JsonNode pack : packs) {
            Offer offer = offer(pack);
            if (offer != null) {
                into.add(offer);
            }
        }
    }

    private static Offer offer(JsonNode pack) {
        String id = text(pack, "id");
        String url = text(pack, "url");
        JsonNode revision = pack.get("revision");
        if (!SAFE_ID.matcher(id).matches() || !isHttps(url) || revision == null || !revision.canConvertToInt()
            || revision.asInt() < 1) {
            return null;
        }
        String sha256 = text(pack, "sha256");
        if (!sha256.isEmpty() && !SHA256.matcher(sha256).matches()) {
            return null; // a checksum that cannot be checked must not be silently ignored
        }
        JsonNode size = pack.get("size");
        JsonNode format = pack.get("format");
        if (format != null && !InventoryIconPack.isPackFormat(format)) {
            return null; // a pack that says it needs something this version cannot read must not be taken for format 1
        }
        String name = text(pack, "name");
        return new Offer(id, name.isEmpty() ? id : name, text(pack, "minecraft"), revision.asInt(), url,
            sha256.toLowerCase(java.util.Locale.ROOT), size != null && size.canConvertToLong() ? size.asLong() : -1,
            text(pack, "notes"), format == null ? 1 : format.asInt());
    }

    /**
     * The pack to offer: the newest revision of the installed pack, or, when none is installed or the installed one
     * predates pack ids, the first listed pack that is made for this Minecraft version. A pack whose format this
     * version does not understand is never offered. Of two offers with the same revision the one with the higher
     * format wins.
     *
     * @param installedId the id of the installed pack, or {@code null} when there is none or it does not say
     */
    static Offer pick(List<Offer> offers, String installedId, String minecraftVersion) {
        return pick(offers, installedId, minecraftVersion, InventoryIconPack.SUPPORTED_FORMAT);
    }

    /** {@link #pick(List, String, String)} for a version that understands pack formats up to {@code supportedFormat}. */
    static Offer pick(List<Offer> offers, String installedId, String minecraftVersion, int supportedFormat) {
        Offer best = null;
        String wanted = installedId;
        for (Offer offer : offers) {
            if (offer.format > supportedFormat) {
                continue; // made for a newer DiscordSync: it would not be drawn right here
            }
            boolean fits = wanted != null ? offer.id.equals(wanted)
                : offer.minecraft.isEmpty() || offer.minecraft.equals(minecraftVersion);
            if (!fits) {
                continue;
            }
            if (wanted == null) {
                wanted = offer.id; // the first fitting pack decides which pack this is
            }
            if (best == null || offer.revision > best.revision
                || offer.revision == best.revision && offer.format > best.format) {
                best = offer;
            }
        }
        return best;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value != null && value.isTextual() ? value.asText().trim() : "";
    }

    private static boolean isHttps(String url) {
        try {
            URI uri = new URI(url);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null;
        } catch (URISyntaxException e) {
            return false;
        }
    }
}
