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

    // ------------------------------------------------------------------ the inventory icon pack and its updates

    private static final String ICON = "discordsync:inventory/example/0";
    private static final String PACK_URL = "https://example.com/packs/example-2.zip";
    private static final String META_R1 = "{\"id\":\"example\",\"name\":\"Example pack\",\"revision\":1}";
    private static final String META_R2 = "{\"id\":\"example\",\"name\":\"Example pack\",\"revision\":2}";

    private static byte[] pack(String metadata, int color) throws IOException {
        Map<String, byte[]> files = new java.util.LinkedHashMap<String, byte[]>(
            new MemoryAssets().texture(ICON, 16, 16, color).files);
        if (metadata != null) {
            files.put("discordsync-pack.json", metadata.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        return zip(files);
    }

    private static String sha256(byte[] bytes) throws Exception {
        StringBuilder hex = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }

    /** A pack list with one pack on offer; {@code sha256} is what the list claims the download hashes to. */
    private static String list(int revision, String sha256, long size, String notes) {
        return "{\"packs\":[{\"id\":\"example\",\"name\":\"Example pack\",\"minecraft\":\"1.0\",\"revision\":" + revision
            + ",\"url\":\"" + PACK_URL + "\",\"sha256\":\"" + sha256 + "\",\"size\":" + size
            + ",\"notes\":\"" + notes + "\"}]}";
    }

    private Path installed(byte[] pack) throws IOException {
        Path file = InventoryIconPack.locate(dir);
        Files.createDirectories(file.getParent());
        Files.write(file, pack);
        return file;
    }

    private void offline() {
        config.set(Options.ASSETS_DOWNLOAD, false);
        platform.mods = new MemoryAssets().font();
    }

    private void awaitUpdateCheck() throws Exception {
        assets.checkInventoryIconUpdate().get(5, TimeUnit.SECONDS);
    }

    @Test
    void installsTheListedPackWhenNoneIsInstalled() throws Exception {
        offline();
        byte[] pack = pack(META_R2, 0xFF123456);
        http.serve(Options.ICON_PACK_LIST_URL, list(2, sha256(pack), pack.length, "Adds machines."));
        http.serve(PACK_URL, pack);

        String message = assets.updateInventoryIcons().get(5, TimeUnit.SECONDS);
        awaitSettled();

        assertThat(message).contains("installed").contains("Example pack, revision 2").contains("Adds machines.");
        assertThat(Files.readAllBytes(InventoryIconPack.locate(dir))).isEqualTo(pack);
        assertThat(assets.library().get().texture(ICON).get().pixel(0, 0)).isEqualTo(0xFF123456);
        assertThat(http.gets).containsExactly(Options.ICON_PACK_LIST_URL, PACK_URL);
        assertThat(assets.inventoryIconStatus()).isEqualTo("Example pack, revision 2");
    }

    @Test
    void installsThePackThisVersionShippedWithWhenTheListCannotBeRead() throws Exception {
        offline();
        byte[] pack = pack(null, 0xFF123456);
        http.serve(Options.BUILT_IN_ICON_PACK_URL, pack); // the list answers 404

        String message = assets.updateInventoryIcons().get(5, TimeUnit.SECONDS);
        awaitSettled();

        assertThat(message).contains("installed");
        assertThat(Files.readAllBytes(InventoryIconPack.locate(dir))).isEqualTo(pack);
        assertThat(platform.log.warnings).anyMatch(w -> w.contains("pack list") && w.contains("HTTP 404"));
    }

    @Test
    void anOlderRevisionIsReplacedAndTheOldPackIsKept() throws Exception {
        offline();
        byte[] old = pack(META_R1, 0xFF111111);
        byte[] newer = pack(META_R2, 0xFF222222);
        installed(old);
        http.serve(Options.ICON_PACK_LIST_URL, list(2, sha256(newer), newer.length, ""));
        http.serve(PACK_URL, newer);
        assets.refresh();
        awaitSettled();
        assertThat(assets.library().get().texture(ICON).get().pixel(0, 0)).isEqualTo(0xFF111111);

        String message = assets.updateInventoryIcons().get(5, TimeUnit.SECONDS);
        awaitSettled();

        assertThat(message).contains("updated to Example pack, revision 2").contains("revision 1")
            .contains(InventoryIconPack.PREVIOUS_NAME);
        assertThat(Files.readAllBytes(InventoryIconPack.locate(dir))).isEqualTo(newer);
        assertThat(Files.readAllBytes(InventoryIconPack.locate(dir).resolveSibling(InventoryIconPack.PREVIOUS_NAME)))
            .isEqualTo(old);
        assertThat(assets.library().get().texture(ICON).get().pixel(0, 0)).as("the new icons are in use")
            .isEqualTo(0xFF222222);
    }

    @Test
    void aPackFromBeforeRevisionsCountsAsRevisionOne() throws Exception {
        offline();
        byte[] legacy = pack(null, 0xFF111111);
        byte[] newer = pack(META_R2, 0xFF222222);
        installed(legacy);
        http.serve(Options.ICON_PACK_LIST_URL, list(2, sha256(newer), newer.length, ""));
        http.serve(PACK_URL, newer);

        assertThat(assets.updateInventoryIcons().get(5, TimeUnit.SECONDS)).contains("updated").contains("it was revision 1");
        assertThat(Files.readAllBytes(InventoryIconPack.locate(dir))).isEqualTo(newer);
    }

    @Test
    void saysSoAndDownloadsNothingWhenThePackIsUpToDate() throws Exception {
        offline();
        byte[] current = pack(META_R2, 0xFF222222);
        installed(current);
        http.serve(Options.ICON_PACK_LIST_URL, list(2, sha256(current), current.length, ""));

        assertThat(assets.updateInventoryIcons().get(5, TimeUnit.SECONDS)).contains("up to date")
            .contains("Example pack, revision 2");

        assertThat(http.gets).containsExactly(Options.ICON_PACK_LIST_URL);
        assertThat(Files.readAllBytes(InventoryIconPack.locate(dir))).isEqualTo(current);
    }

    @Test
    void aDownloadThatDoesNotMatchItsListedChecksumChangesNothing() throws Exception {
        offline();
        byte[] old = pack(META_R1, 0xFF111111);
        byte[] newer = pack(META_R2, 0xFF222222);
        Path file = installed(old);
        http.serve(Options.ICON_PACK_LIST_URL, list(2, sha256(old), newer.length, "")); // the checksum of another file
        http.serve(PACK_URL, newer);

        assertThatThrownBy(() -> assets.updateInventoryIcons().get(5, TimeUnit.SECONDS))
            .isInstanceOf(ExecutionException.class)
            .hasCauseInstanceOf(IOException.class)
            .hasMessageContaining("checksum");

        assertThat(Files.readAllBytes(file)).isEqualTo(old);
        try (java.util.stream.Stream<Path> files = Files.list(file.getParent())) {
            assertThat(files).containsExactly(file);
        }
    }

    @Test
    void aDownloadOfTheWrongSizeIsRefused() throws Exception {
        offline();
        byte[] newer = pack(META_R2, 0xFF222222);
        http.serve(Options.ICON_PACK_LIST_URL, list(2, sha256(newer), newer.length + 1, ""));
        http.serve(PACK_URL, newer);

        assertThatThrownBy(() -> assets.updateInventoryIcons().get(5, TimeUnit.SECONDS))
            .hasCauseInstanceOf(IOException.class).hasMessageContaining("size");
        assertThat(Files.exists(InventoryIconPack.locate(dir))).isFalse();
    }

    @Test
    void anUnreachablePackListIsReportedWhenThereIsAPackToUpdate() throws Exception {
        offline();
        installed(pack(META_R1, 0xFF111111)); // the list answers 404

        assertThatThrownBy(() -> assets.updateInventoryIcons().get(5, TimeUnit.SECONDS))
            .hasCauseInstanceOf(IOException.class).hasMessageContaining("Could not look up the newest");
    }

    @Test
    void aPackFromAnAdminsOwnLinkIsInstalledOnceAndNeverReplaced() throws Exception {
        offline();
        String url = "https://example.com/inventory-icons.zip";
        config.set(Options.ASSETS_INVENTORY_ICONS_URL, url);
        byte[] pack = pack(null, 0xFF123456);
        http.serve(url, pack);

        assertThat(assets.updateInventoryIcons().get(5, TimeUnit.SECONDS)).contains("installed");
        awaitSettled();
        assertThat(Files.readAllBytes(InventoryIconPack.locate(dir))).isEqualTo(pack);
        assertThat(assets.library().get().texture(ICON).get().pixel(0, 0)).isEqualTo(0xFF123456);

        assertThat(assets.updateInventoryIcons().get(5, TimeUnit.SECONDS)).contains("already installed")
            .contains("assets.inventory-icons-url");
        assertThat(http.gets).as("no pack list is read for it").containsExactly(url);
    }

    @Test
    void theOldDefaultLinkStillMeansLetDiscordSyncManageIt() throws Exception {
        offline();
        config.set(Options.ASSETS_INVENTORY_ICONS_URL, Options.LEGACY_ICON_PACK_URL);
        byte[] pack = pack(META_R2, 0xFF123456);
        http.serve(Options.ICON_PACK_LIST_URL, list(2, sha256(pack), pack.length, ""));
        http.serve(PACK_URL, pack);

        assertThat(assets.updateInventoryIcons().get(5, TimeUnit.SECONDS)).contains("installed");
        assertThat(http.gets).containsExactly(Options.ICON_PACK_LIST_URL, PACK_URL);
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

        assertThatThrownBy(() -> assets.updateInventoryIcons().get(5, TimeUnit.SECONDS))
            .isInstanceOf(ExecutionException.class)
            .hasCauseInstanceOf(IOException.class)
            .hasMessageContaining("assets other than valid captured inventory icons");

        try (java.util.stream.Stream<Path> files = Files.list(dir.resolve("assets"))) {
            assertThat(files).isEmpty();
        }
        assertThat(assets.library()).isPresent();
    }

    @Test
    void theUpdateCheckRecommendsANewerRevisionAndSaysSoOnce() throws Exception {
        offline();
        byte[] old = pack(META_R1, 0xFF111111);
        installed(old);
        http.serve(Options.ICON_PACK_LIST_URL, list(2, "", -1, "Adds machines."));
        assets.refresh();
        awaitSettled();
        assertThat(assets.inventoryIconUpdate()).isEmpty();

        awaitUpdateCheck();
        awaitUpdateCheck();

        IconPackUpdate update = assets.inventoryIconUpdate().get();
        assertThat(update.latestRevision()).isEqualTo(2);
        assertThat(update.installedRevision()).isEqualTo(1);
        assertThat(update.summary()).contains("Example pack").contains("revision 2").contains("Adds machines.");
        assertThat(assets.inventoryIconStatus()).contains("revision 1").contains("revision 2 is available")
            .contains("/discord update-icons");
        assertThat(platform.log.infos).filteredOn(l -> l.contains("newer inventory icon pack")).hasSize(1);
        assertThat(Files.readAllBytes(InventoryIconPack.locate(dir))).as("nothing is downloaded by a check")
            .isEqualTo(old);
        assertThat(http.gets).doesNotContain(PACK_URL);
    }

    @Test
    void theRecommendationEndsOnceThePackIsUpdated() throws Exception {
        offline();
        installed(pack(META_R1, 0xFF111111));
        byte[] newer = pack(META_R2, 0xFF222222);
        http.serve(Options.ICON_PACK_LIST_URL, list(2, sha256(newer), newer.length, ""));
        http.serve(PACK_URL, newer);
        awaitUpdateCheck();
        assertThat(assets.inventoryIconUpdate()).isPresent();

        assets.updateInventoryIcons().get(5, TimeUnit.SECONDS);

        assertThat(assets.inventoryIconUpdate()).isEmpty();
        assertThat(assets.inventoryIconStatus()).isEqualTo("Example pack, revision 2");
    }

    // ------------------------------------------------------------------ progress and being told

    private static final class Lines implements java.util.function.Consumer<String> {
        final java.util.List<String> lines = new java.util.concurrent.CopyOnWriteArrayList<String>();

        @Override
        public void accept(String line) {
            lines.add(line);
        }

        void await(String start) throws InterruptedException {
            long deadline = System.currentTimeMillis() + 5000;
            while (System.currentTimeMillis() < deadline) {
                for (String line : lines) {
                    if (line.startsWith(start)) {
                        return;
                    }
                }
                Thread.sleep(10);
            }
            throw new AssertionError("no line starting with \"" + start + "\" in " + lines);
        }
    }

    private void aNewerRevisionIsOnOffer(byte[] newer) {
        http.serve(Options.ICON_PACK_LIST_URL, list(2, sha256Quietly(newer), newer.length, ""));
        http.serve(PACK_URL, newer);
    }

    private static String sha256Quietly(byte[] bytes) {
        try {
            return sha256(bytes);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void anUpdateTellsWhatItDownloadsHowFarItHasComeAndThatItIsInstalling() throws Exception {
        offline();
        installed(pack(META_R1, 0xFF111111));
        aNewerRevisionIsOnOffer(pack(META_R2, 0xFF222222));
        Lines told = new Lines();

        String result = assets.updateInventoryIcons(told).get(5, TimeUnit.SECONDS);

        assertThat(told.lines).hasSize(6);
        assertThat(told.lines.get(0)).startsWith("Downloading Example pack, revision 2 (").endsWith(" MB)...");
        assertThat(told.lines.get(1)).startsWith("Downloading... 25% (").contains(" of ");
        assertThat(told.lines.get(2)).startsWith("Downloading... 50% (");
        assertThat(told.lines.get(3)).startsWith("Downloading... 75% (");
        assertThat(told.lines.get(4)).isEqualTo("Download finished, checking it...");
        assertThat(told.lines.get(5)).isEqualTo("Installing it and reloading the item textures...");
        assertThat(told.lines).as("the result is the future's, not a progress line").doesNotContain(result);
    }

    @Test
    void aDownloadWhoseSizeTheServerDoesNotAnnounceUsesTheSizeOfTheList() throws Exception {
        offline();
        installed(pack(META_R1, 0xFF111111));
        aNewerRevisionIsOnOffer(pack(META_R2, 0xFF222222));
        http.announceDownloadSize = false;
        Lines told = new Lines();

        assets.updateInventoryIcons(told).get(5, TimeUnit.SECONDS);

        assertThat(told.lines).filteredOn(l -> l.startsWith("Downloading... ")).hasSize(3);
    }

    @Test
    void aDownloadOfAnUnknownSizeDoesNotFloodTheAdminWithLines() throws Exception {
        offline();
        http.serve(Options.BUILT_IN_ICON_PACK_URL, pack(null, 0xFF123456)); // no list, so no size to go by
        http.announceDownloadSize = false;
        Lines told = new Lines();

        assets.updateInventoryIcons(told).get(5, TimeUnit.SECONDS);

        assertThat(told.lines).containsExactly("Downloading the inventory icon pack...",
            "Download finished, checking it...", "Installing it and reloading the item textures...");
    }

    @Test
    void nothingIsToldWhenThereIsNothingToDownload() throws Exception {
        offline();
        byte[] current = pack(META_R2, 0xFF222222);
        installed(current);
        http.serve(Options.ICON_PACK_LIST_URL, list(2, sha256(current), current.length, ""));
        Lines told = new Lines();

        assets.updateInventoryIcons(told).get(5, TimeUnit.SECONDS);

        assertThat(told.lines).isEmpty();
    }

    @Test
    void anAdminWhoAsksWhileAnUpdateIsRunningFollowsItInsteadOfStartingAnother() throws Exception {
        offline();
        installed(pack(META_R1, 0xFF111111));
        aNewerRevisionIsOnOffer(pack(META_R2, 0xFF222222));
        java.util.concurrent.CountDownLatch gate = new java.util.concurrent.CountDownLatch(1);
        Lines first = new Lines();
        Lines second = new Lines();

        java.util.concurrent.CompletableFuture<String> one;
        try {
            http.downloadGate = gate;
            one = assets.updateInventoryIcons(first);
            first.await("Downloading Example pack"); // the worker is now waiting for the gate
            java.util.concurrent.CompletableFuture<String> two = assets.updateInventoryIcons(second);
            assertThat(two).as("not started twice").isSameAs(one);
            assertThat(second.lines).hasSize(1);
            assertThat(second.lines.get(0))
                .startsWith("An update is already running: Downloading Example pack, revision 2");
        } finally {
            gate.countDown();
        }
        one.get(5, TimeUnit.SECONDS);

        assertThat(http.gets).filteredOn(PACK_URL::equals).hasSize(1);
        assertThat(second.lines).as("it saw the rest as well").contains("Download finished, checking it...",
            "Installing it and reloading the item textures...");
        assertThat(first.lines).as("the first admin is not told about the second").doesNotContain(second.lines.get(0));
    }

    @Test
    void aWatcherThatFailsDoesNotStopTheInstall() throws Exception {
        offline();
        installed(pack(META_R1, 0xFF111111));
        byte[] newer = pack(META_R2, 0xFF222222);
        aNewerRevisionIsOnOffer(newer);

        String result = assets.updateInventoryIcons(line -> {
            throw new IllegalStateException("the admin logged out");
        }).get(5, TimeUnit.SECONDS);

        assertThat(result).contains("updated to Example pack, revision 2");
        assertThat(Files.readAllBytes(InventoryIconPack.locate(dir))).isEqualTo(newer);
    }

    @Test
    void aFailedUpdateIsReportedAndTheNextOneStartsFresh() throws Exception {
        offline();
        byte[] old = pack(META_R1, 0xFF111111);
        installed(old);
        byte[] newer = pack(META_R2, 0xFF222222);
        http.serve(Options.ICON_PACK_LIST_URL, list(2, sha256(old), newer.length, "")); // another file's checksum
        http.serve(PACK_URL, newer);
        Lines told = new Lines();

        assertThatThrownBy(() -> assets.updateInventoryIcons(told).get(5, TimeUnit.SECONDS))
            .hasCauseInstanceOf(IOException.class).hasMessageContaining("checksum");
        assertThat(told.lines).contains("Download finished, checking it...")
            .doesNotContain("Installing it and reloading the item textures...");
        int heard = told.lines.size();

        aNewerRevisionIsOnOffer(newer); // the list is right now
        Lines later = new Lines();
        assertThat(assets.updateInventoryIcons(later).get(5, TimeUnit.SECONDS)).contains("updated");

        assertThat(later.lines).contains("Installing it and reloading the item textures...");
        assertThat(told.lines).as("the failed update's watcher was let go").hasSize(heard);
    }

    @Test
    void theListenerHearsOfANewRevisionOnceAndAgainForAnEvenNewerOne() throws Exception {
        offline();
        installed(pack(META_R1, 0xFF111111));
        http.serve(Options.ICON_PACK_LIST_URL, list(2, "", -1, ""));
        java.util.List<Integer> told = new java.util.concurrent.CopyOnWriteArrayList<Integer>();
        assets.whenInventoryIconUpdateFound(update -> told.add(update.latestRevision()));

        awaitUpdateCheck();
        awaitUpdateCheck();
        assertThat(told).containsExactly(2);

        http.serve(Options.ICON_PACK_LIST_URL, list(3, "", -1, ""));
        awaitUpdateCheck();
        assertThat(told).containsExactly(2, 3);
    }

    @Test
    void theListenerHearsNothingWhenThePackIsUpToDateOrTheCheckIsOff() throws Exception {
        offline();
        installed(pack(META_R2, 0xFF222222));
        java.util.List<Integer> told = new java.util.concurrent.CopyOnWriteArrayList<Integer>();
        assets.whenInventoryIconUpdateFound(update -> told.add(update.latestRevision()));
        http.serve(Options.ICON_PACK_LIST_URL, list(2, "", -1, ""));
        awaitUpdateCheck();

        http.serve(Options.ICON_PACK_LIST_URL, list(3, "", -1, ""));
        config.set(Options.ASSETS_CHECK_ICON_UPDATES, false);
        awaitUpdateCheck();

        assertThat(told).isEmpty();
    }

    @Test
    void aListenerThatFailsDoesNotBreakTheCheck() throws Exception {
        offline();
        installed(pack(META_R1, 0xFF111111));
        http.serve(Options.ICON_PACK_LIST_URL, list(2, "", -1, ""));
        assets.whenInventoryIconUpdateFound(update -> {
            throw new IllegalStateException("no players");
        });

        awaitUpdateCheck();

        assertThat(assets.inventoryIconUpdate()).isPresent();
    }

    @Test
    void theUpdateCheckDoesNothingWhenItIsTurnedOffOrThereIsNothingToUpdate() throws Exception {
        offline();
        http.serve(Options.ICON_PACK_LIST_URL, list(2, "", -1, ""));

        awaitUpdateCheck(); // no pack installed
        assertThat(assets.inventoryIconUpdate()).isEmpty();
        assertThat(assets.inventoryIconStatus()).contains("not installed");

        installed(pack(META_R1, 0xFF111111));
        config.set(Options.ASSETS_CHECK_ICON_UPDATES, false);
        awaitUpdateCheck();
        assertThat(assets.inventoryIconUpdate()).isEmpty();

        config.set(Options.ASSETS_CHECK_ICON_UPDATES, true);
        config.set(Options.ASSETS_ICON_PACK_LIST_URL, "");
        awaitUpdateCheck();
        assertThat(assets.inventoryIconUpdate()).isEmpty();

        config.set(Options.ASSETS_ICON_PACK_LIST_URL, Options.ICON_PACK_LIST_URL);
        config.set(Options.ASSETS_INVENTORY_ICONS_URL, "https://example.com/mine.zip"); // an admin's own pack
        awaitUpdateCheck();
        assertThat(assets.inventoryIconUpdate()).isEmpty();
        assertThat(http.gets).isEmpty();
    }

    @Test
    void anUnreachableListDuringACheckIsQuiet() throws Exception {
        offline();
        installed(pack(META_R1, 0xFF111111)); // the list answers 404

        awaitUpdateCheck();

        assertThat(assets.inventoryIconUpdate()).isEmpty();
        assertThat(platform.log.warnings).isEmpty();
        assertThat(platform.log.errors).isEmpty();
    }

    @Test
    void aMissingOrMalformedMetadataFileMeansRevisionOne() throws Exception {
        Path none = installed(pack(null, 0xFF111111));
        assertThat(InventoryIconPack.readInstalled(none).revision).isEqualTo(1);
        assertThat(InventoryIconPack.readInstalled(none).id).isNull();

        Path bad = installed(pack("{\"id\":\"../evil\",\"revision\":-4}", 0xFF111111));
        assertThat(InventoryIconPack.readInstalled(bad).revision).isEqualTo(1);
        assertThat(InventoryIconPack.readInstalled(bad).id).isNull();

        Path garbage = installed(pack("not json", 0xFF111111));
        assertThat(InventoryIconPack.readInstalled(garbage).revision).isEqualTo(1);

        assertThat(InventoryIconPack.readInstalled(dir.resolve("assets").resolve("absent.zip"))).isNull();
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
