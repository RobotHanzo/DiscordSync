package dev.robothanzo.discordsync.core.assets;

import dev.robothanzo.discordsync.core.config.Options;
import dev.robothanzo.discordsync.core.item.InventoryRecipes;
import dev.robothanzo.discordsync.core.item.ItemSnapshot;
import dev.robothanzo.discordsync.core.platform.ItemSupport;
import dev.robothanzo.discordsync.core.platform.PlatformPlayer;
import dev.robothanzo.discordsync.core.render.Texture;
import dev.robothanzo.discordsync.core.testsupport.FakeHttp;
import dev.robothanzo.discordsync.core.testsupport.FakePlatform;
import dev.robothanzo.discordsync.core.testsupport.MemoryAssets;
import dev.robothanzo.discordsync.core.testsupport.TestConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * The slim inventory icon pack end to end: what the {@link AssetManager} builds from the installed pack draws the
 * pictures the pack's recipes describe, and a replaced pack is drawn from its own recipes.
 */
class InventoryRecipePackTest {

    private static final String REGISTRY = "gregtech:gt.blockmachines";
    private static final String PACK_URL = "https://example.com/packs/example-2.zip";

    @TempDir
    Path dir;

    private TestConfig config;
    private FakePlatform platform;
    private FakeHttp http;
    private AssetManager assets;

    @BeforeEach
    void setUp() {
        config = new TestConfig();
        config.set(Options.ASSETS_DOWNLOAD, false);
        platform = new FakePlatform(dir);
        platform.items = new ItemSupport() {
            @Override
            public Optional<ItemSnapshot> heldItem(PlatformPlayer player) {
                return Optional.empty();
            }
        };
        platform.mods = new MemoryAssets().font()
            .texture("test:blocks/red", 16, 16, 0xFFFF0000)
            .texture("test:blocks/green", 16, 16, 0xFF00FF00);
        http = new FakeHttp();
        assets = new AssetManager(platform, config, http);
    }

    @AfterEach
    void tearDown() {
        assets.shutdown();
    }

    private static String icon(int meta) {
        String id = Base64.getUrlEncoder().withoutPadding().encodeToString(REGISTRY.getBytes(StandardCharsets.UTF_8));
        return "discordsync:inventory/" + id + "/" + meta;
    }

    private static String recipe(int meta, String texture) {
        return REGISTRY + "\t" + meta + "\t\tcube;1.0;" + texture + ";" + texture + ";" + texture + "\n";
    }

    private static byte[] pack(int revision, String recipes, Map<String, byte[]> icons) throws IOException {
        Map<String, byte[]> files = new LinkedHashMap<String, byte[]>(icons);
        files.put("discordsync-pack.json", ("{\"id\":\"example\",\"name\":\"Example pack\",\"revision\":" + revision
            + ",\"format\":2}").getBytes(StandardCharsets.UTF_8));
        files.put(InventoryRecipes.ENTRY, recipes.getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> file : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(file.getKey()));
                zip.write(file.getValue());
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    /** One captured picture, because a pack must carry at least one. */
    private static Map<String, byte[]> someIcon(int argb) {
        return new MemoryAssets().texture("discordsync:inventory/b3Ro/0", 16, 16, argb).files;
    }

    private void awaitSettled() throws Exception {
        long deadline = System.currentTimeMillis() + 5000;
        while (assets.status().equals("loading...") && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }
    }

    private void install(byte[] pack) throws IOException {
        Path file = InventoryIconPack.locate(dir);
        Files.createDirectories(file.getParent());
        Files.write(file, pack);
    }

    private static String sha256(byte[] bytes) throws Exception {
        StringBuilder hex = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }

    @Test
    void drawsTheIconsOfTheInstalledPackFromItsRecipes() throws Exception {
        install(pack(1, recipe(11, "test:blocks/red"), someIcon(0xFF123456)));

        assets.refresh();
        awaitSettled();

        Texture machine = assets.library().get().texture(icon(11)).get();
        assertThat(machine.width()).isEqualTo(64);
        // GregTech's lighting, the measured factor of each face on top of the view's own 100, 80 and 60 %
        assertThat(machine.pixel(32, 16)).as("the top of the cube, unshaded").isEqualTo(0xFFFF0000);
        assertThat(machine.pixel(16, 40) >>> 24).isEqualTo(255);
        assertThat(machine.pixel(16, 40) >> 16 & 0xFF).as("the left face, 80 % x its factor")
            .isCloseTo((int) Math.round(255 * InventoryRecipes.LEFT_RELATIVE_LIGHT * 0.8), within(1));
        assertThat(machine.pixel(48, 40) >> 16 & 0xFF).as("the right face, 60 % x its factor")
            .isCloseTo((int) Math.round(255 * InventoryRecipes.RIGHT_RELATIVE_LIGHT * 0.6), within(1));
        assertThat(assets.library().get().texture(icon(12))).as("no recipe, no file").isEmpty();
    }

    @Test
    void aPictureInThePackWinsOverItsRecipe() throws Exception {
        Map<String, byte[]> icons = new LinkedHashMap<String, byte[]>(someIcon(0xFF123456));
        icons.putAll(new MemoryAssets().texture(icon(11), 64, 64, 0xFF0000FF).files);
        install(pack(1, recipe(11, "test:blocks/red") + recipe(12, "test:blocks/red"), icons));

        assets.refresh();
        awaitSettled();

        assertThat(assets.library().get().texture(icon(11)).get().pixel(0, 0)).as("the file").isEqualTo(0xFF0000FF);
        assertThat(assets.library().get().texture(icon(12)).get().pixel(32, 16)).as("the recipe").isEqualTo(0xFFFF0000);
    }

    @Test
    void aFullPackWithoutRecipesStillWorks() throws Exception {
        install(pack(1, "# no recipes here\n", someIcon(0xFF123456)));

        assets.refresh();
        awaitSettled();

        assertThat(assets.library().get().texture("discordsync:inventory/b3Ro/0").get().pixel(0, 0))
            .isEqualTo(0xFF123456);
        assertThat(assets.library().get().texture(icon(11))).isEmpty();
        assertThat(platform.log.warnings).isEmpty();
    }

    @Test
    void aMalformedRecipeLineIsReportedWithItsNumberAndTheRestOfThePackStillDraws() throws Exception {
        install(pack(1, "# header\nnot a recipe\n" + recipe(11, "test:blocks/red"), someIcon(0xFF123456)));

        assets.refresh();
        awaitSettled();

        assertThat(assets.library().get().texture(icon(11))).isPresent();
        assertThat(platform.log.warnings).hasSize(1);
        assertThat(platform.log.warnings.get(0)).contains("line 2");
    }

    @Test
    void anUpdatedPackIsDrawnFromItsOwnRecipesNotTheOldOnes() throws Exception {
        byte[] first = pack(1, recipe(11, "test:blocks/red"), someIcon(0xFF123456));
        byte[] second = pack(2, recipe(11, "test:blocks/green"), someIcon(0xFF123456));
        install(first);
        assets.refresh();
        awaitSettled();
        assertThat(assets.library().get().texture(icon(11)).get().pixel(32, 16)).isEqualTo(0xFFFF0000);
        http.serve(Options.ICON_PACK_LIST_URL, "{\"packs\":[{\"id\":\"example\",\"name\":\"Example pack\","
            + "\"minecraft\":\"1.0\",\"revision\":2,\"url\":\"" + PACK_URL + "\",\"sha256\":\"" + sha256(second)
            + "\",\"size\":" + second.length + ",\"notes\":\"\"}]}");
        http.serve(PACK_URL, second);

        assertThat(assets.updateInventoryIcons().get(5, TimeUnit.SECONDS)).contains("updated");
        awaitSettled();

        assertThat(assets.library().get().texture(icon(11)).get().pixel(32, 16)).isEqualTo(0xFF00FF00);
    }
}
