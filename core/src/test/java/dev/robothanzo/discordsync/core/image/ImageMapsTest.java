package dev.robothanzo.discordsync.core.image;

import dev.robothanzo.discordsync.core.config.Options;
import dev.robothanzo.discordsync.core.testsupport.FakeHttp;
import dev.robothanzo.discordsync.core.testsupport.FakePlatform;
import dev.robothanzo.discordsync.core.testsupport.FakePlayer;
import dev.robothanzo.discordsync.core.testsupport.MutableClock;
import dev.robothanzo.discordsync.core.testsupport.RecordingMaps;
import dev.robothanzo.discordsync.core.testsupport.TestConfig;
import dev.robothanzo.discordsync.core.text.McText;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

class ImageMapsTest {

    private static final String URL = "https://cdn.discordapp.com/attachments/1/2/cat.png?ex=1&is=2&hm=3";

    @TempDir
    Path dir;

    private TestConfig config;
    private FakePlatform platform;
    private FakeHttp http;
    private MutableClock clock;
    private RecordingMaps maps;
    private ImageMaps images;
    private FakePlayer steve;
    private List<String> replies;

    @BeforeEach
    void setUp() throws Exception {
        config = new TestConfig();
        platform = new FakePlatform(dir);
        maps = new RecordingMaps();
        platform.maps = maps;
        http = new FakeHttp();
        clock = new MutableClock();
        images = new ImageMaps(platform, config, http, clock);
        steve = platform.addPlayer("Steve");
        http.serve(URL, redPng());
        replies = new CopyOnWriteArrayList<String>();
    }

    @AfterEach
    void tearDown() {
        images.shutdown();
    }

    private static byte[] redPng() throws Exception {
        int[] pixels = new int[32 * 32];
        Arrays.fill(pixels, 0xFFFF0000);
        return ImageCodec.encodePng(pixels, 32, 32);
    }

    /** Runs a request and waits for its outcome: the final reply is the one that starts with a check or a cross. */
    private void request(String id) throws Exception {
        int before = outcomes();
        images.request(steve, id, (McText message) -> replies.add(message.toPlain()));
        long deadline = System.currentTimeMillis() + 5000;
        while (outcomes() == before && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }
    }

    private int outcomes() {
        int count = 0;
        for (String reply : replies) {
            if (reply.startsWith("✔") || reply.startsWith("✘")) {
                count++;
            }
        }
        return count;
    }

    private String lastReply() {
        return replies.get(replies.size() - 1);
    }

    // ------------------------------------------------------------------ registry

    @Test
    void imagesGetShortIdsAndTheNewestIsTheDefault() {
        String first = images.register("a.png", URL, 10, "Alex");
        String second = images.register("b.png", URL, 10, "Alex");

        assertThat(first).isNotEqualTo(second);
        assertThat(images.latestId()).isEqualTo(second);
    }

    @Test
    void onlyDiscordsCdnOverHttpsIsTrusted() {
        assertThat(ImageMaps.isTrusted("https://cdn.discordapp.com/a.png")).isTrue();
        assertThat(ImageMaps.isTrusted("https://media.discordapp.net/a.png")).isTrue();
        assertThat(ImageMaps.isTrusted("http://cdn.discordapp.com/a.png")).isFalse();
        assertThat(ImageMaps.isTrusted("https://evil.example.com/a.png")).isFalse();
        assertThat(ImageMaps.isTrusted("https://cdn.discordapp.com.evil.example/a.png")).isFalse();
        assertThat(ImageMaps.isTrusted("https://user@cdn.discordapp.com/a.png")).isFalse();
        assertThat(ImageMaps.isTrusted("https://localhost/a.png")).isFalse();
        assertThat(ImageMaps.isTrusted("file:///etc/passwd")).isFalse();
        assertThat(ImageMaps.isTrusted("not a url")).isFalse();
    }

    @Test
    void anImageIsOfferedOnlyWhenMapsWorkAndItIsSmallEnough() {
        assertThat(images.isOffered(URL, 1024)).isTrue();
        assertThat(images.isOffered(URL, -1)).as("unknown size").isTrue();
        assertThat(images.isOffered(URL, 9L * 1024 * 1024)).as("over the 8 MB default").isFalse();
        assertThat(images.isOffered("https://evil.example.com/a.png", 10)).isFalse();

        config.set(Options.IMAGES_ENABLED, false);
        assertThat(images.isOffered(URL, 10)).isFalse();
        config.set(Options.IMAGES_ENABLED, true);
        platform.maps = null;
        assertThat(images.isOffered(URL, 10)).isFalse();
    }

    @Test
    void namesAndAuthorsFromDiscordCannotInjectFormatting() throws Exception {
        String id = images.register("§c§lEVIL§r.png", URL, 10, "§4Mallory\n");

        request(id);

        assertThat(maps.names.get(0)).isEqualTo("Discord: EVIL.png");
        assertThat(maps.descriptions.get(0)).isEqualTo("Posted by Mallory");
    }

    // ------------------------------------------------------------------ requests

    @Test
    void aRequestDownloadsConvertsAndHandsTheMapToThePlayer() throws Exception {
        String id = images.register("cat.png", URL, 100, "Alex");

        request(id);

        assertThat(http.gets).containsExactly(URL);
        assertThat(maps.pixels).hasSize(1);
        assertThat(maps.pixels.get(0)).hasSize(128 * 128);
        assertThat(maps.pixels.get(0)[64 * 128 + 64]).as("a solid red picture becomes red map pixels").isEqualTo((byte) 6);
        assertThat(maps.knownIds.get(0)).isEqualTo(-1);
        assertThat(maps.names.get(0)).isEqualTo("Discord: cat.png");
        assertThat(maps.descriptions.get(0)).isEqualTo("Posted by Alex");
        assertThat(replies).anyMatch(r -> r.contains("Fetching cat.png"));
        assertThat(lastReply()).contains("Here is cat.png as a map");
    }

    @Test
    void askingWithoutAnIdUsesTheLatestImage() throws Exception {
        images.register("old.png", "https://cdn.discordapp.com/old.png", 1, "A");
        images.register("cat.png", URL, 1, "B");

        request(null);

        assertThat(http.gets).containsExactly(URL);
    }

    @Test
    void askingAgainReusesTheFinishedConversionAndTheExistingMap() throws Exception {
        String id = images.register("cat.png", URL, 100, "Alex");
        config.set(Options.IMAGES_COOLDOWN, 0);

        request(id);
        request(id);

        assertThat(http.gets).as("downloaded once").hasSize(1);
        assertThat(maps.knownIds).containsExactly(-1, 7);
        assertThat(maps.pixels).hasSize(2);
    }

    @Test
    void theCooldownStopsRapidRepeatsAndExpires() throws Exception {
        String id = images.register("cat.png", URL, 100, "Alex");

        request(id);
        int handed = maps.pixels.size();
        request(id);

        assertThat(lastReply()).contains("Please wait 3 more seconds");
        assertThat(maps.pixels).hasSize(handed);

        clock.advanceSeconds(4);
        request(id);

        assertThat(maps.pixels).hasSize(handed + 1);
    }

    @Test
    void anUnknownIdExplainsItself() throws Exception {
        request("zzzz");

        assertThat(lastReply()).contains("not available any more");
        assertThat(http.gets).isEmpty();
    }

    @Test
    void withNoImagesYetThereIsNothingToShow() throws Exception {
        request(null);

        assertThat(lastReply()).contains("No image has been posted");
    }

    @Test
    void aPlatformWithoutMapSupportSaysSo() throws Exception {
        platform.maps = null;

        request(images.register("cat.png", URL, 1, "A"));

        assertThat(lastReply()).contains("cannot show images on maps");
    }

    @Test
    void turningTheFeatureOffRefuses() throws Exception {
        config.set(Options.IMAGES_ENABLED, false);

        request(images.register("cat.png", URL, 1, "A"));

        assertThat(lastReply()).contains("turned off");
    }

    @Test
    void anImageThatIsNotOnDiscordIsNeverDownloaded() throws Exception {
        request(images.register("x.png", "https://internal.example/admin.png", 1, "A"));

        assertThat(lastReply()).contains("not hosted on Discord");
        assertThat(http.gets).isEmpty();
    }

    @Test
    void anImageOverTheSizeLimitIsRefusedBeforeDownloading() throws Exception {
        config.set(Options.IMAGES_MAX_SIZE, 1);

        request(images.register("big.png", URL, 5L * 1024 * 1024, "A"));

        assertThat(lastReply()).contains("larger than the 1 MB limit");
        assertThat(http.gets).isEmpty();
    }

    @Test
    void anExpiredLinkIsExplained() throws Exception {
        http.resources.clear(); // the fake answers 404 for anything it does not know

        request(images.register("cat.png", URL, 1, "A"));

        assertThat(lastReply()).contains("HTTP 404").contains("expired");
        assertThat(maps.pixels).isEmpty();
    }

    @Test
    void somethingThatIsNotAnImageIsReportedNotCrashed() throws Exception {
        http.serve(URL, "<html>definitely not a picture</html>");

        request(images.register("cat.png", URL, 1, "A"));

        assertThat(lastReply()).contains("Could not load cat.png").contains("not an image format");
        assertThat(maps.pixels).isEmpty();
    }

    @Test
    void whenThePlatformCannotCreateAnotherMapThePlayerIsTold() throws Exception {
        maps.refuse = true;

        request(images.register("cat.png", URL, 1, "A"));

        assertThat(lastReply()).contains("could not create another map");
    }

    @Test
    void aPlayerWhoLeftWhileTheImageWasPreparedGetsNothing() throws Exception {
        platform.deferServerThread = true;
        String id = images.register("cat.png", URL, 1, "A");

        images.request(steve, id, message -> replies.add(message.toPlain()));
        long deadline = System.currentTimeMillis() + 5000;
        while (platform.deferred.isEmpty() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }
        platform.players.clear(); // they disconnected while the picture was being prepared
        platform.deferred.get(0).run();

        assertThat(maps.pixels).isEmpty();
        assertThat(outcomes()).isZero();
    }
}
