package dev.robothanzo.discordsync.core.command;

import dev.robothanzo.discordsync.core.config.Options;
import dev.robothanzo.discordsync.core.image.ImageCodec;
import dev.robothanzo.discordsync.core.testsupport.CoreFixture;
import dev.robothanzo.discordsync.core.testsupport.FakeConsole;
import dev.robothanzo.discordsync.core.testsupport.FakePlayer;
import dev.robothanzo.discordsync.core.testsupport.RecordingMaps;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class DiscordCommandMapTest {

    private static final String CAT = "https://cdn.discordapp.com/attachments/1/2/cat.png";

    @TempDir
    Path dir;

    private CoreFixture fixture;
    private DiscordCommand command;
    private FakePlayer steve;
    private RecordingMaps maps;

    @BeforeEach
    void setUp() throws Exception {
        fixture = CoreFixture.create(dir).enableAndConnect();
        command = fixture.core.commands();
        steve = fixture.platform.addPlayer("Steve");
        maps = new RecordingMaps();
    }

    @AfterEach
    void tearDown() {
        fixture.close();
    }

    private void run(FakePlayer who, String... args) {
        command.execute(who, args);
    }

    private void awaitReply(FakePlayer who, String fragment) throws Exception {
        long deadline = System.currentTimeMillis() + 5000;
        while (!who.receivedJoined().contains(fragment) && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }
    }

    @Test
    void theCommandIsHiddenWhereMapsAreNotSupported() {
        run(steve, "help");

        assertThat(steve.receivedJoined()).doesNotContain("/discord map");
        assertThat(command.complete(steve, new String[] {"m"})).doesNotContain("map");
    }

    @Test
    void whereMapsAreSupportedItIsListedForEveryone() {
        fixture.platform.maps = maps;

        run(steve, "help");

        assertThat(steve.receivedJoined()).contains("/discord map [id]").contains("Look at an image posted in Discord");
        assertThat(command.complete(steve, new String[] {"ma"})).containsExactly("map");
    }

    @Test
    void usedWhereUnsupportedItSaysSoInsteadOfFailingSilently() {
        run(steve, "map");

        assertThat(steve.receivedJoined()).contains("not available on this server");
    }

    @Test
    void theConsoleCannotHoldAMap() {
        fixture.platform.maps = maps;
        FakeConsole console = new FakeConsole();

        command.execute(console, new String[] {"map"});

        assertThat(console.receivedJoined()).contains("Only players can hold a map");
    }

    @Test
    void withNoImageYetItExplains() throws Exception {
        fixture.platform.maps = maps;

        run(steve, "map");
        awaitReply(steve, "No image");

        assertThat(steve.receivedJoined()).contains("No image has been posted in Discord since the server started");
    }

    @Test
    void anUnknownIdIsReported() throws Exception {
        fixture.platform.maps = maps;

        run(steve, "map", "nonsense");
        awaitReply(steve, "not available any more");

        assertThat(steve.receivedJoined()).contains("not available any more");
    }

    @Test
    void givesTheLatestImageAsAMapEndToEnd() throws Exception {
        fixture.platform.maps = maps;
        fixture.http.serve(CAT, ImageCodec.encodePng(new int[] {0xFF00FF00, 0xFF00FF00, 0xFF00FF00, 0xFF00FF00}, 2, 2));
        fixture.core.images().register("cat.png", CAT, 100, "Alex");

        run(steve, "map");
        awaitReply(steve, "in your hand");

        assertThat(steve.receivedJoined()).contains("Fetching cat.png").contains("Showing cat.png in your hand");
        assertThat(maps.pixels).hasSize(1);
        assertThat(maps.pixels.get(0)[64 * 128 + 64]).as("green").isEqualTo((byte) 10);
        assertThat(maps.recipients).containsExactly("Steve");
    }

    @Test
    void theFeatureCanBeSwitchedOffInTheConfig() throws Exception {
        fixture.platform.maps = maps;
        fixture.core.configManager().set(Options.IMAGES_ENABLED, "false");

        run(steve, "map");

        assertThat(steve.receivedJoined()).contains("not available on this server");
        run(steve, "help");
        assertThat(steve.receivedJoined()).doesNotContain("/discord map [id]");
    }

    @Test
    void statusReportsBothFeatures() {
        FakeConsole console = new FakeConsole();
        fixture.platform.maps = maps;

        command.execute(console, new String[] {"status"});

        assertThat(console.receivedJoined()).contains("Images as maps: on").contains("Item pictures: not supported here");
    }
}
