package dev.robothanzo.discordsync.core.assets;

import dev.robothanzo.discordsync.core.testsupport.FakeHttp;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IconPackManifestTest {

    private static final String SHA = "0123456789abcdef0123456789ABCDEF0123456789abcdef0123456789abcdef";

    private static String pack(String id, int revision, String minecraft) {
        return "{\"id\":\"" + id + "\",\"name\":\"Pack " + id + "\",\"minecraft\":\"" + minecraft + "\",\"revision\":"
            + revision + ",\"url\":\"https://example.com/" + id + "-" + revision + ".zip\"}";
    }

    private static List<IconPackManifest.Offer> parse(String json) throws IOException {
        return IconPackManifest.parse(json.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void readsEveryFieldOfAPack() throws Exception {
        List<IconPackManifest.Offer> offers = parse("{\"packs\":[{\"id\":\"gtnh-2.9.2\",\"name\":\" GTNH 2.9.2 \","
            + "\"minecraft\":\"1.7.10\",\"revision\":2,\"url\":\"https://example.com/p.zip\",\"sha256\":\"" + SHA
            + "\",\"size\":1234,\"notes\":\"Adds machines.\"}]}");

        assertThat(offers).hasSize(1);
        IconPackManifest.Offer offer = offers.get(0);
        assertThat(offer.id).isEqualTo("gtnh-2.9.2");
        assertThat(offer.name).isEqualTo("GTNH 2.9.2");
        assertThat(offer.minecraft).isEqualTo("1.7.10");
        assertThat(offer.revision).isEqualTo(2);
        assertThat(offer.url).isEqualTo("https://example.com/p.zip");
        assertThat(offer.sha256).as("normalised to lowercase").isEqualTo(SHA.toLowerCase());
        assertThat(offer.size).isEqualTo(1234);
        assertThat(offer.notes).isEqualTo("Adds machines.");
    }

    @Test
    void theOptionalFieldsDefault() throws Exception {
        IconPackManifest.Offer offer = parse("{\"packs\":[{\"id\":\"a\",\"revision\":1,\"url\":\"https://e.com/a.zip\"}]}")
            .get(0);

        assertThat(offer.name).as("the id stands in for a missing name").isEqualTo("a");
        assertThat(offer.minecraft).isEmpty();
        assertThat(offer.sha256).isEmpty();
        assertThat(offer.size).isEqualTo(-1);
        assertThat(offer.notes).isEmpty();
    }

    @Test
    void aMalformedPackIsSkippedAndTheRestStillRead() throws Exception {
        String good = pack("good", 3, "1.7.10");
        List<IconPackManifest.Offer> offers = parse("{\"packs\":[" + String.join(",",
            "{\"id\":\"no-url\",\"revision\":1}",
            "{\"id\":\"../escape\",\"revision\":1,\"url\":\"https://e.com/a.zip\"}",
            "{\"id\":\"plain-http\",\"revision\":1,\"url\":\"http://e.com/a.zip\"}",
            "{\"id\":\"credentials\",\"revision\":1,\"url\":\"https://user:pw@e.com/a.zip\"}",
            "{\"id\":\"zero\",\"revision\":0,\"url\":\"https://e.com/a.zip\"}",
            "{\"id\":\"text-revision\",\"revision\":\"two\",\"url\":\"https://e.com/a.zip\"}",
            "{\"id\":\"no-revision\",\"url\":\"https://e.com/a.zip\"}",
            "{\"id\":\"short-sha\",\"revision\":1,\"url\":\"https://e.com/a.zip\",\"sha256\":\"abc\"}",
            "\"not an object\"",
            good) + "]}");

        assertThat(offers).extracting(o -> o.id).containsExactly("good");
    }

    @Test
    void aListThatIsNotAListIsAnError() {
        assertThatThrownBy(() -> parse("not json")).isInstanceOf(IOException.class).hasMessageContaining("not valid JSON");
        assertThatThrownBy(() -> parse("{}")).isInstanceOf(IOException.class).hasMessageContaining("\"packs\"");
        assertThatThrownBy(() -> parse("{\"packs\":{}}")).isInstanceOf(IOException.class);
        assertThatThrownBy(() -> parse("")).isInstanceOf(IOException.class);
    }

    @Test
    void fetchReadsTheListFromTheNetwork() throws Exception {
        FakeHttp http = new FakeHttp().serve("https://example.com/list.json", "{\"packs\":[" + pack("a", 1, "") + "]}");

        assertThat(IconPackManifest.fetch(http, "https://example.com/list.json")).hasSize(1);
        assertThatThrownBy(() -> IconPackManifest.fetch(http, "https://example.com/missing.json"))
            .isInstanceOf(IOException.class).hasMessageContaining("HTTP 404");
    }

    // ------------------------------------------------------------------ pick

    @Test
    void anInstalledPackIsOfferedItsNewestRevisionOnly() throws Exception {
        List<IconPackManifest.Offer> offers = parse("{\"packs\":[" + String.join(",",
            pack("a", 1, "1.7.10"), pack("b", 9, "1.7.10"), pack("a", 3, "1.7.10"), pack("a", 2, "1.7.10")) + "]}");

        IconPackManifest.Offer offer = IconPackManifest.pick(offers, "a", "1.7.10");

        assertThat(offer.id).isEqualTo("a");
        assertThat(offer.revision).isEqualTo(3);
    }

    @Test
    void anInstalledPackThatIsNotListedGetsNoOffer() throws Exception {
        List<IconPackManifest.Offer> offers = parse("{\"packs\":[" + pack("b", 2, "1.7.10") + "]}");

        assertThat(IconPackManifest.pick(offers, "a", "1.7.10")).isNull();
        assertThat(IconPackManifest.pick(Collections.<IconPackManifest.Offer>emptyList(), null, "1.7.10")).isNull();
    }

    @Test
    void withoutAnInstalledPackTheFirstOneForThisMinecraftVersionIsOffered() throws Exception {
        List<IconPackManifest.Offer> offers = parse("{\"packs\":[" + String.join(",",
            pack("modern", 5, "1.20.1"), pack("old", 1, "1.7.10"), pack("old", 2, "1.7.10"),
            pack("other-old", 9, "1.7.10")) + "]}");

        IconPackManifest.Offer offer = IconPackManifest.pick(offers, null, "1.7.10");

        assertThat(offer.id).as("the first fitting pack decides which pack it is").isEqualTo("old");
        assertThat(offer.revision).isEqualTo(2);
        assertThat(IconPackManifest.pick(offers, null, "1.12.2")).isNull();
    }

    @Test
    void aPackThatDoesNotSayWhichVersionItIsForFitsAnyVersion() throws Exception {
        List<IconPackManifest.Offer> offers = Arrays.asList(parse("{\"packs\":[" + pack("any", 1, "") + "]}").get(0));

        assertThat(IconPackManifest.pick(offers, null, "1.7.10")).isNotNull();
    }

    // ------------------------------------------------------------------ pack formats

    /** A pack of the given format, as the maintainers would list it. */
    private static String formatted(String id, int revision, int format) {
        String entry = pack(id, revision, "1.7.10");
        return entry.substring(0, entry.length() - 1) + ",\"format\":" + format + "}";
    }

    private static String list(String packs, String packs2) {
        return "{\"packs\":[" + packs + "]" + (packs2 == null ? "" : ",\"packs2\":[" + packs2 + "]") + "}";
    }

    @Test
    void aPackListFromBeforePackFormatsReadsAsFormatOne() throws Exception {
        List<IconPackManifest.Offer> offers = parse(list(pack("a", 1, "1.7.10") + "," + pack("a", 2, "1.7.10"), null));

        assertThat(offers).extracting(o -> o.format).containsExactly(1, 1);
    }

    @Test
    void readsTheFormatOfAPackAndTheSecondList() throws Exception {
        List<IconPackManifest.Offer> offers = parse(list(pack("a", 4, "1.7.10"),
            formatted("a", 5, 2) + "," + formatted("b", 1, 3)));

        assertThat(offers).extracting(o -> o.id + "/" + o.revision + "/" + o.format)
            .as("the first list, then the second, in the order written")
            .containsExactly("a/4/1", "a/5/2", "b/1/3");
    }

    @Test
    void aFormatThatIsNotAPositiveNumberSkipsThePackInsteadOfPassingItOffAsFormatOne() throws Exception {
        List<IconPackManifest.Offer> offers = parse(list(pack("ok", 1, "1.7.10") + "," + String.join(",",
            "{\"id\":\"zero\",\"revision\":1,\"url\":\"https://e.com/a.zip\",\"format\":0}",
            "{\"id\":\"text\",\"revision\":1,\"url\":\"https://e.com/a.zip\",\"format\":\"two\"}",
            "{\"id\":\"huge\",\"revision\":1,\"url\":\"https://e.com/a.zip\",\"format\":99999999999}"), null));

        assertThat(offers).extracting(o -> o.id).containsExactly("ok");
    }

    @Test
    void theSecondListIsOptionalAndAnythingButAnArrayInItsPlaceIsIgnored() throws Exception {
        assertThat(parse("{\"packs\":[" + pack("a", 1, "") + "],\"packs2\":{}}")).hasSize(1);
        assertThat(parse("{\"packs\":[" + pack("a", 1, "") + "],\"packs2\":\"later\"}")).hasSize(1);
        assertThat(parse("{\"packs\":[" + pack("a", 1, "") + "],\"packs2\":[]}")).hasSize(1);
        assertThatThrownBy(() -> parse("{\"packs2\":[" + pack("a", 1, "") + "]}"))
            .as("the list every version reads must be there").isInstanceOf(IOException.class);
    }

    @Test
    void aMalformedPackOfTheSecondListIsSkippedLikeAnyOther() throws Exception {
        List<IconPackManifest.Offer> offers = parse(list(pack("a", 1, ""),
            "{\"id\":\"no-url\",\"revision\":2,\"format\":2}," + formatted("a", 3, 2)));

        assertThat(offers).extracting(o -> o.revision).containsExactly(1, 3);
    }

    @Test
    void withoutAnInstalledPackTheSlimPackIsPreferredWhenThisVersionSupportsIt() throws Exception {
        List<IconPackManifest.Offer> offers = parse(list(pack("gtnh", 4, "1.7.10"), formatted("gtnh", 5, 2)));

        IconPackManifest.Offer offer = IconPackManifest.pick(offers, null, "1.7.10", 2);

        assertThat(offer.revision).isEqualTo(5);
        assertThat(offer.format).isEqualTo(2);
    }

    @Test
    void aFullPackAlreadyInstalledIsToldAboutTheNewerSlimRevision() throws Exception {
        List<IconPackManifest.Offer> offers = parse(list(pack("gtnh", 4, "1.7.10"), formatted("gtnh", 5, 2)));

        assertThat(IconPackManifest.pick(offers, "gtnh", "1.7.10", 2).revision).isEqualTo(5);
    }

    @Test
    void aSlimPackThatThisVersionDoesNotSupportIsNeverOffered() throws Exception {
        List<IconPackManifest.Offer> offers = parse(list(pack("gtnh", 4, "1.7.10"), formatted("gtnh", 5, 2)));

        IconPackManifest.Offer installed = IconPackManifest.pick(offers, "gtnh", "1.7.10", 1);
        IconPackManifest.Offer fresh = IconPackManifest.pick(offers, null, "1.7.10", 1);

        assertThat(installed.revision).as("the newest pack it can use").isEqualTo(4);
        assertThat(fresh.revision).isEqualTo(4);
        assertThat(IconPackManifest.pick(parse(list("", formatted("gtnh", 5, 2))), null, "1.7.10", 1))
            .as("a list of nothing but slim packs has nothing for it").isNull();
        assertThat(IconPackManifest.pick(parse(list("", formatted("gtnh", 5, 2))), "gtnh", "1.7.10", 1)).isNull();
    }

    @Test
    void theRunningVersionUsesItsOwnLimitByDefault() throws Exception {
        List<IconPackManifest.Offer> offers = parse(list(pack("gtnh", 4, "1.7.10"),
            formatted("gtnh", 5, InventoryIconPack.SUPPORTED_FORMAT) + ","
                + formatted("gtnh", 6, InventoryIconPack.SUPPORTED_FORMAT + 1)));

        assertThat(IconPackManifest.pick(offers, "gtnh", "1.7.10").revision).isEqualTo(5);
    }

    @Test
    void anUnsupportedPackDoesNotDecideWhichPackAFreshServerGets() throws Exception {
        List<IconPackManifest.Offer> offers = parse(list(formatted("future", 9, 3) + "," + pack("gtnh", 4, "1.7.10"),
            null));

        assertThat(IconPackManifest.pick(offers, null, "1.7.10", 2).id).isEqualTo("gtnh");
    }

    @Test
    void ofTwoOffersWithTheSameRevisionTheHigherFormatWins() throws Exception {
        List<IconPackManifest.Offer> offers = parse(list(pack("gtnh", 5, "1.7.10"), formatted("gtnh", 5, 2)));

        assertThat(IconPackManifest.pick(offers, "gtnh", "1.7.10", 2).format).isEqualTo(2);
        assertThat(IconPackManifest.pick(offers, "gtnh", "1.7.10", 1).format).isEqualTo(1);
    }

    @Test
    void aNewerFullRevisionStillBeatsAnOlderSlimOne() throws Exception {
        List<IconPackManifest.Offer> offers = parse(list(pack("gtnh", 6, "1.7.10"), formatted("gtnh", 5, 2)));

        assertThat(IconPackManifest.pick(offers, null, "1.7.10", 2).revision).isEqualTo(6);
    }
}
