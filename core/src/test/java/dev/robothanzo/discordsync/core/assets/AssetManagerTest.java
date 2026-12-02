package dev.robothanzo.discordsync.core.assets;

import dev.robothanzo.discordsync.core.config.Options;
import dev.robothanzo.discordsync.core.item.ItemSnapshot;
import dev.robothanzo.discordsync.core.platform.ItemSupport;
import dev.robothanzo.discordsync.core.platform.PlatformPlayer;
import dev.robothanzo.discordsync.core.testsupport.FakeHttp;
import dev.robothanzo.discordsync.core.testsupport.FakePlatform;
import dev.robothanzo.discordsync.core.testsupport.MemoryAssets;
import dev.robothanzo.discordsync.core.testsupport.TestConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AssetManagerTest {

    @TempDir
    Path dir;

    private TestConfig config;
    private FakePlatform platform;
    private FakeHttp http;
    private AssetManager assets;

    @BeforeEach
    void setUp() {
        config = new TestConfig();
        platform = new FakePlatform(dir);
        platform.items = new ItemSupport() {
            @Override
            public Optional<ItemSnapshot> heldItem(PlatformPlayer player) {
                return Optional.empty();
            }
        };
        http = new FakeHttp();
        assets = new AssetManager(platform, config, http);
    }

    @AfterEach
    void tearDown() {
        assets.shutdown();
    }

    private void awaitSettled() throws Exception {
        long deadline = System.currentTimeMillis() + 5000;
        while (assets.status().equals("loading...") && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }
    }

    private static byte[] zip(Map<String, byte[]> files) throws IOException {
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

    @Test
    void isReadyOnceAPackProvidesTheFont() throws Exception {
        config.set(Options.ASSETS_DOWNLOAD, false);
        platform.mods = new MemoryAssets().font();

        assets.refresh();
        awaitSettled();

        assertThat(assets.library()).isPresent();
        assertThat(assets.status()).startsWith("ready").contains("mod textures");
        assertThat(platform.log.infos).anyMatch(s -> s.contains("Item pictures are ready"));
    }

    @Test
    void needsNothingWhileItemPicturesAreOff() throws Exception {
        config.set(Options.ITEMS_DISCORD_IMAGES, false);

        assets.refresh();

        assertThat(assets.library()).isEmpty();
        assertThat(assets.status()).contains("not needed");
        assertThat(http.gets).as("nothing is downloaded when it is not needed").isEmpty();
    }

    @Test
    void needsNothingOnAPlatformWithoutItemSupport() {
        platform.items = null;

        assets.refresh();

        assertThat(assets.status()).contains("not needed");
        assertThat(http.gets).isEmpty();
    }

    @Test
    void withoutAnyFontItExplainsWhatToDo() throws Exception {
        config.set(Options.ASSETS_DOWNLOAD, false);

        assets.refresh();
        awaitSettled();

        assertThat(assets.library()).isEmpty();
        assertThat(assets.status()).startsWith("unavailable");
        assertThat(platform.log.warnings).anyMatch(w -> w.contains("Item pictures are unavailable")
            && w.contains("assets.download-client"));
    }

    @Test
    void aFailedDownloadIsReportedWithTheCauseAndAdvice() throws Exception {
        // downloading is on by default, and the fake network knows nothing
        assets.refresh();
        awaitSettled();

        assertThat(assets.library()).isEmpty();
        assertThat(platform.log.warnings).anyMatch(w -> w.contains("Could not get the Minecraft 1.0 client from Mojang")
            && w.contains("internet access"));
    }

    @Test
    void downloadsTheVanillaClientAndUsesItsFont() throws Exception {
        MemoryAssets font = new MemoryAssets().font();
        byte[] jar = zip(font.files);
        StringBuilder sha = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-1").digest(jar)) {
            sha.append(String.format("%02x", b));
        }
        String versionUrl = "https://piston-meta.mojang.com/v1/packages/x/1.0.json";
        String jarUrl = "https://launcher.mojang.com/v1/objects/y/client.jar";
        http.serve(ClientJarDownloader.MANIFEST_URL, "{\"versions\":[{\"id\":\"1.0\",\"url\":\"" + versionUrl + "\"}]}");
        http.serve(versionUrl, "{\"downloads\":{\"client\":{\"sha1\":\"" + sha + "\",\"url\":\"" + jarUrl + "\"}}}");
        http.serve(jarUrl, jar);

        assets.refresh();
        awaitSettled();

        assertThat(assets.library()).isPresent();
        assertThat(Files.exists(dir.resolve("assets").resolve("client-1.0.jar"))).isTrue();
    }

    @Test
    void anAdminsResourcePackIsSearchedBeforeTheDownloadedJar() throws Exception {
        config.set(Options.ASSETS_DOWNLOAD, false);
        MemoryAssets pack = new MemoryAssets().font().texture("minecraft:items/apple", 16, 16, 0xFF123456);
        Files.write(dir.resolve("mypack.zip"), zip(pack.files));
        config.set(Options.ASSETS_PACKS, java.util.Collections.singletonList("mypack.zip"));

        assets.refresh();
        awaitSettled();

        assertThat(assets.library()).isPresent();
        assertThat(assets.library().get().texture("minecraft:items/apple").get().pixel(0, 0)).isEqualTo(0xFF123456);
    }

    @Test
    void loadsTheInventoryIconPackFromTheAssetsDirectory() throws Exception {
        config.set(Options.ASSETS_DOWNLOAD, false);
        platform.mods = new MemoryAssets().font();
        MemoryAssets pack = new MemoryAssets().texture("discordsync:inventory/example/0", 16, 16, 0xFF123456);
        Path directory = Files.createDirectories(dir.resolve("assets"));
        Files.write(directory.resolve("inventory-icons.zip"), zip(pack.files));

        assets.refresh();
        awaitSettled();

        assertThat(assets.library().get().texture("discordsync:inventory/example/0").get().pixel(0, 0))
            .isEqualTo(0xFF123456);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "https://example.com/inventory-icons.zip")
    void downloadsAnInventoryPackAndRefreshesTheLibrary(String configuredUrl) throws Exception {
        if (configuredUrl != null) {
            config.set(Options.ASSETS_INVENTORY_ICONS_URL, configuredUrl);
        }
        String url = configuredUrl == null || configuredUrl.isEmpty()
            ? "https://github.com/RobotHanzo/DiscordSync/releases/download/gtnh-icons-2.9.2/inventory-icons.zip"
            : configuredUrl;
        config.set(Options.ASSETS_DOWNLOAD, false);
        platform.mods = new MemoryAssets().font();
        String icon = "discordsync:inventory/example/0";
        byte[] pack = zip(new MemoryAssets().texture(icon, 16, 16, 0xFF123456).files);
        http.serve(url, pack);

        assertThat(assets.downloadInventoryIcons().get(5, TimeUnit.SECONDS)).isTrue();
        awaitSettled();

        assertThat(Files.readAllBytes(InventoryIconPack.locate(dir))).isEqualTo(pack);
        assertThat(assets.library().get().texture(icon).get().pixel(0, 0)).isEqualTo(0xFF123456);
        assertThat(assets.downloadInventoryIcons().get(5, TimeUnit.SECONDS)).isFalse();
        assertThat(http.gets).containsExactly(url);
    }

    @Test
    void rejectsAResourcePackWithNoCapturedIconsAndKeepsTheCurrentLibrary() throws Exception {
        String url = "https://example.com/inventory-icons.zip";
        config.set(Options.ASSETS_INVENTORY_ICONS_URL, url);
        config.set(Options.ASSETS_DOWNLOAD, false);
        platform.mods = new MemoryAssets().font();
        http.serve(url, zip(new MemoryAssets().font().files));
        assets.refresh();
        awaitSettled();

        assertThatThrownBy(() -> assets.downloadInventoryIcons().get(5, TimeUnit.SECONDS))
            .isInstanceOf(ExecutionException.class)
            .hasCauseInstanceOf(IOException.class)
            .hasMessageContaining("assets other than valid captured inventory icons");

        try (java.util.stream.Stream<Path> files = Files.list(dir.resolve("assets"))) {
            assertThat(files).isEmpty();
        }
        assertThat(assets.library()).isPresent();
    }

    @Test
    void aMissingResourcePackIsAWarningNotAFailure() throws Exception {
        config.set(Options.ASSETS_DOWNLOAD, false);
        platform.mods = new MemoryAssets().font();
        config.set(Options.ASSETS_PACKS, java.util.Collections.singletonList("does-not-exist.zip"));

        assets.refresh();
        awaitSettled();

        assertThat(assets.library()).isPresent();
        assertThat(platform.log.warnings).anyMatch(w -> w.contains("does-not-exist.zip"));
    }

    @Test
    void aMalformedResourcePackPathIsAWarningNotAStuckWorker() throws Exception {
        config.set(Options.ASSETS_DOWNLOAD, false);
        platform.mods = new MemoryAssets().font();
        config.set(Options.ASSETS_PACKS, java.util.Arrays.asList("bad\u0000name.zip", "also-missing.zip"));

        assets.refresh();
        awaitSettled();

        assertThat(assets.status()).startsWith("ready");
        assertThat(platform.log.warnings).anyMatch(w -> w.contains("also-missing.zip"));
        assertThat(platform.log.warnings).filteredOn(w -> w.startsWith("Could not open the resource pack")).hasSize(2);
    }

    @Test
    void aNewerRefreshSupersedesAnOlderOne() throws Exception {
        config.set(Options.ASSETS_DOWNLOAD, false);
        platform.mods = new MemoryAssets().font();

        assets.refresh();
        config.set(Options.ITEMS_DISCORD_IMAGES, false);
        assets.refresh();
        awaitSettled();
        Thread.sleep(200); // let the first build finish and notice it was superseded

        assertThat(assets.library()).isEmpty();
        assertThat(assets.status()).contains("not needed");
    }
}
