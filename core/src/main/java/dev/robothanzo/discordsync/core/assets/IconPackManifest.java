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
 */
final class IconPackManifest {

    static final long MAX_BYTES = 256L * 1024;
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

        Offer(String id, String name, String minecraft, int revision, String url, String sha256, long size,
              String notes) {
            this.id = id;
            this.name = name;
            this.minecraft = minecraft;
            this.revision = revision;
            this.url = url;
            this.sha256 = sha256;
            this.size = size;
            this.notes = notes;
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

    /** Reads a manifest. A pack that is malformed is skipped rather than failing the whole list. */
    static List<Offer> parse(byte[] json) throws IOException {
        JsonNode root;
        try {
            root = JSON.readTree(json);
        } catch (IOException e) {
            throw new IOException("the pack list is not valid JSON", e);
        }
        JsonNode packs = root == null ? null : root.get("packs");
        if (packs == null || !packs.isArray()) {
            throw new IOException("the pack list has no \"packs\" array");
        }
        List<Offer> offers = new ArrayList<Offer>();
        for (JsonNode pack : packs) {
            Offer offer = offer(pack);
            if (offer != null) {
                offers.add(offer);
            }
        }
        return offers;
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
        String name = text(pack, "name");
        return new Offer(id, name.isEmpty() ? id : name, text(pack, "minecraft"), revision.asInt(), url,
            sha256.toLowerCase(java.util.Locale.ROOT), size != null && size.canConvertToLong() ? size.asLong() : -1,
            text(pack, "notes"));
    }

    /**
     * The pack to offer: the newest revision of the installed pack, or, when none is installed or the installed one
     * predates pack ids, the first listed pack that is made for this Minecraft version.
     *
     * @param installedId the id of the installed pack, or {@code null} when there is none or it does not say
     */
    static Offer pick(List<Offer> offers, String installedId, String minecraftVersion) {
        Offer best = null;
        String wanted = installedId;
        for (Offer offer : offers) {
            boolean fits = wanted != null ? offer.id.equals(wanted)
                : offer.minecraft.isEmpty() || offer.minecraft.equals(minecraftVersion);
            if (!fits) {
                continue;
            }
            if (wanted == null) {
                wanted = offer.id; // the first fitting pack decides which pack this is
            }
            if (best == null || offer.revision > best.revision) {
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
