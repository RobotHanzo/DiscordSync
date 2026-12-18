package dev.robothanzo.discordsync.core.assets;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * DiscordSync 0.4.2 to 0.4.5 read the pack list with code that knows nothing of pack formats, and such a server must
 * never be offered, updated to or installed with a slim pack (it would show blank icons for what the pack leaves out).
 * This copies what those versions do, so that the pack list in this repository can be checked against them.
 */
class LegacyClientPackListTest {

    // ------------------------------------------------------------------ the pack list reader of 0.4.2 - 0.4.5

    /** What the old reader keeps of a pack, and (for the assertions only) the {@code format} it never looked at. */
    private static final class Released {
        final String id;
        final String minecraft;
        final int revision;
        final int formatTheReaderIgnores;

        Released(String id, String minecraft, int revision, int formatTheReaderIgnores) {
            this.id = id;
            this.minecraft = minecraft;
            this.revision = revision;
            this.formatTheReaderIgnores = formatTheReaderIgnores;
        }

        @Override
        public String toString() {
            return id + " r" + revision + " (format " + formatTheReaderIgnores + ")";
        }
    }

    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");
    private static final Pattern SHA256 = Pattern.compile("[0-9a-fA-F]{64}");
    private static final ObjectMapper JSON = new ObjectMapper();

    /** {@code IconPackManifest.parse} of v0.4.2..v0.4.5, which are the same in all four. */
    private static List<Released> releasedParse(byte[] json) throws IOException {
        JsonNode root = JSON.readTree(json);
        JsonNode packs = root == null ? null : root.get("packs");
        if (packs == null || !packs.isArray()) {
            throw new IOException("the pack list has no \"packs\" array");
        }
        List<Released> offers = new ArrayList<Released>();
        for (JsonNode pack : packs) {
            String id = text(pack, "id");
            String url = text(pack, "url");
            JsonNode revision = pack.get("revision");
            if (!SAFE_ID.matcher(id).matches() || !isHttps(url) || revision == null || !revision.canConvertToInt()
                || revision.asInt() < 1) {
                continue;
            }
            String sha256 = text(pack, "sha256");
            if (!sha256.isEmpty() && !SHA256.matcher(sha256).matches()) {
                continue;
            }
            JsonNode format = pack.get("format");
            offers.add(new Released(id, text(pack, "minecraft"), revision.asInt(),
                format != null && format.canConvertToInt() ? format.asInt() : 1));
        }
        return offers;
    }

    /** {@code IconPackManifest.pick} of v0.4.2..v0.4.5. */
    private static Released releasedPick(List<Released> offers, String installedId, String minecraftVersion) {
        Released best = null;
        String wanted = installedId;
        for (Released offer : offers) {
            boolean fits = wanted != null ? offer.id.equals(wanted)
                : offer.minecraft.isEmpty() || offer.minecraft.equals(minecraftVersion);
            if (!fits) {
                continue;
            }
            if (wanted == null) {
                wanted = offer.id;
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

    // ------------------------------------------------------------------ the checks

    private static String entry(String id, int revision, String extra) {
        return "{\"id\":\"" + id + "\",\"name\":\"" + id + "\",\"minecraft\":\"1.7.10\",\"revision\":" + revision
            + ",\"url\":\"https://example.com/" + id + "-r" + revision + ".zip\",\"sha256\":\"" + repeat('a', 64)
            + "\",\"size\":10" + extra + "}";
    }

    private static String repeat(char c, int times) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < times; i++) {
            text.append(c);
        }
        return text.toString();
    }

    private static final String FULL_R4 = entry("gtnh", 4, "");
    private static final String SLIM_R5 = entry("gtnh", 5, ",\"format\":2");

    private static byte[] bytes(String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }

    /** The slim pack where the maintainers must put it: in the list the old versions do not read. */
    private static final String LIST = "{\"packs\":[" + FULL_R4 + "],\"packs2\":[" + SLIM_R5 + "]}";

    @Test
    void anOldVersionNeverSeesTheSlimPackWhateverItHasInstalled() throws Exception {
        List<Released> offers = releasedParse(bytes(LIST));

        assertThat(offers).as("it only reads the first list").extracting(o -> o.revision).containsExactly(4);
        assertThat(releasedPick(offers, "gtnh", "1.7.10").formatTheReaderIgnores).as("full pack installed").isEqualTo(1);
        assertThat(releasedPick(offers, "gtnh", "1.7.10").revision).isEqualTo(4);
        assertThat(releasedPick(offers, null, "1.7.10").revision).as("nothing installed, or a pack without an id")
            .isEqualTo(4);
    }

    @Test
    void aSlimPackInTheListEveryVersionReadsWouldBeTakenByAnOldVersion() throws Exception {
        // The reason the slim packs have a list of their own: the old code takes the highest revision of the
        // installed pack's id and looks at nothing else, and a field it does not know changes nothing.
        List<Released> offers = releasedParse(bytes("{\"packs\":[" + FULL_R4 + "," + SLIM_R5 + "]}"));

        assertThat(releasedPick(offers, "gtnh", "1.7.10").formatTheReaderIgnores).isEqualTo(2);
        assertThat(releasedPick(offers, null, "1.7.10").formatTheReaderIgnores).isEqualTo(2);
    }

    @Test
    void aDistinctIdWouldOnlyHelpByTheOrderOfTheList() throws Exception {
        String slimUnderAnotherId = entry("gtnh-slim", 1, ",\"format\":2");
        List<Released> slimLast = releasedParse(bytes("{\"packs\":[" + FULL_R4 + "," + slimUnderAnotherId + "]}"));
        List<Released> slimFirst = releasedParse(bytes("{\"packs\":[" + slimUnderAnotherId + "," + FULL_R4 + "]}"));

        assertThat(releasedPick(slimLast, null, "1.7.10").id).isEqualTo("gtnh");
        assertThat(releasedPick(slimFirst, null, "1.7.10").id).as("a footgun that a second list does not have")
            .isEqualTo("gtnh-slim");
    }

    @Test
    void theCurrentVersionTakesTheSlimPackFromTheSameList() throws Exception {
        List<IconPackManifest.Offer> offers = IconPackManifest.parse(bytes(LIST));

        assertThat(IconPackManifest.pick(offers, "gtnh", "1.7.10").revision).isEqualTo(5);
        assertThat(IconPackManifest.pick(offers, null, "1.7.10").revision).isEqualTo(5);
        assertThat(IconPackManifest.pick(offers, null, "1.7.10").format).isEqualTo(2);
    }

    @Test
    void anOldVersionCannotInstallASlimPackFromADirectLinkEither(@org.junit.jupiter.api.io.TempDir Path dir)
        throws Exception {
        // 0.4.5 accepts no asset in a pack but the inventory PNGs; the recipes file of a slim pack is another one.
        Path zip = dir.resolve("slim.zip");
        try (java.util.zip.ZipOutputStream out = new java.util.zip.ZipOutputStream(Files.newOutputStream(zip))) {
            out.putNextEntry(new java.util.zip.ZipEntry("assets/discordsync/textures/inventory/YQ/0.png"));
            out.write(new byte[] {1});
            out.closeEntry();
            out.putNextEntry(new java.util.zip.ZipEntry(InventoryIconPack.RECIPES_ENTRY));
            out.write("# none\n".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        boolean releasedWouldRefuse = false;
        try (java.util.zip.ZipFile file = new java.util.zip.ZipFile(zip.toFile())) {
            java.util.Enumeration<? extends java.util.zip.ZipEntry> entries = file.entries();
            while (entries.hasMoreElements()) {
                java.util.zip.ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                // InventoryIconPack.validate of v0.4.2..v0.4.5
                if (!entry.isDirectory() && name.startsWith("assets/")
                    && (!name.startsWith("assets/discordsync/textures/inventory/") || !name.endsWith(".png"))) {
                    releasedWouldRefuse = true;
                }
            }
        }

        assertThat(releasedWouldRefuse).isTrue();
    }

    // ------------------------------------------------------------------ the pack list of this repository

    private static Path repositoryPackList() {
        Path dir = Paths.get("").toAbsolutePath();
        for (int i = 0; i < 4 && dir != null; i++, dir = dir.getParent()) {
            Path candidate = dir.resolve("packs").resolve("inventory-icons.json");
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    @Test
    void theRepositoryPackListOffersNoOldVersionAPackItCannotUse() throws Exception {
        Path file = repositoryPackList();
        Assumptions.assumeTrue(file != null, "packs/inventory-icons.json is not above the working directory");
        byte[] json = Files.readAllBytes(file);

        List<Released> offers = releasedParse(json);

        assertThat(offers).isNotEmpty();
        assertThat(offers).as("every pack in the first list is a plain pack of captured PNGs (format 1); packs that "
            + "leave pictures out belong in \"packs2\"").allMatch(o -> o.formatTheReaderIgnores == 1);
        Set<String> ids = new HashSet<String>();
        for (Released offer : offers) {
            ids.add(offer.id);
        }
        for (String id : ids) {
            assertThat(releasedPick(offers, id, "1.7.10").formatTheReaderIgnores).isEqualTo(1);
        }
        assertThat(releasedPick(offers, null, "1.7.10").formatTheReaderIgnores).isEqualTo(1);
    }

    @Test
    void theRepositoryPackListHasEachRevisionOfAPackOnce() throws Exception {
        Path file = repositoryPackList();
        Assumptions.assumeTrue(file != null, "packs/inventory-icons.json is not above the working directory");

        List<IconPackManifest.Offer> offers = IconPackManifest.parse(Files.readAllBytes(file));

        Set<String> seen = new HashSet<String>();
        for (IconPackManifest.Offer offer : offers) {
            assertThat(seen.add(offer.id + " r" + offer.revision))
                .as(offer.id + " revision " + offer.revision + " is listed twice").isTrue();
            assertThat(offer.format).as("the format of " + offer.id + " r" + offer.revision + " (a version that "
                + "cannot use it would never be offered it)").isLessThanOrEqualTo(InventoryIconPack.SUPPORTED_FORMAT);
        }
    }
}
