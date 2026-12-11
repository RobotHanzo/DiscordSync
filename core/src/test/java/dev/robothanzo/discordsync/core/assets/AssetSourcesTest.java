package dev.robothanzo.discordsync.core.assets;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

class AssetSourcesTest {

    @TempDir
    Path dir;

    private Path zip(String name, String entry, String content) throws IOException {
        Path file = dir.resolve(name);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            out.putNextEntry(new ZipEntry(entry));
            out.write(content.getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
            out.putNextEntry(new ZipEntry("assets/minecraft/dir/"));
            out.closeEntry();
        }
        Files.write(file, bytes.toByteArray());
        return file;
    }

    private static String text(AssetSource source, String path) {
        return source.read(path).map(b -> new String(b, StandardCharsets.UTF_8)).orElse(null);
    }

    @Test
    void aZipServesItsFilesAndNothingElse() throws Exception {
        try (ZipAssetSource source = new ZipAssetSource(zip("pack.zip", "assets/minecraft/a.txt", "hello"))) {
            assertThat(text(source, "assets/minecraft/a.txt")).isEqualTo("hello");
            assertThat(source.read("assets/minecraft/missing.txt")).isEmpty();
            assertThat(source.read("assets/minecraft/dir/")).as("a directory entry is not a file").isEmpty();
            assertThat(source.label()).isEqualTo("pack.zip");
        }
    }

    @Test
    void aClosedZipAnswersEmptyInsteadOfThrowing() throws Exception {
        ZipAssetSource source = new ZipAssetSource(zip("pack.zip", "assets/minecraft/a.txt", "hello"));
        source.close();

        assertThat(source.read("assets/minecraft/a.txt")).isEmpty();
    }

    @Test
    void layersAreSearchedInOrderSoTheFirstPackWins() throws Exception {
        try (ZipAssetSource high = new ZipAssetSource(zip("high.zip", "assets/minecraft/a.txt", "from the pack"));
             ZipAssetSource low = new ZipAssetSource(zip("low.zip", "assets/minecraft/a.txt", "from vanilla"))) {
            AssetSource layered = new LayeredAssetSource(Arrays.asList(high, low));

            assertThat(text(layered, "assets/minecraft/a.txt")).isEqualTo("from the pack");
            assertThat(text(new LayeredAssetSource(Arrays.asList(low, high)), "assets/minecraft/a.txt"))
                .isEqualTo("from vanilla");
        }
    }

    @Test
    void aLayerThatLacksTheFileFallsThroughToTheNext() throws Exception {
        try (ZipAssetSource first = new ZipAssetSource(zip("one.zip", "assets/minecraft/only-one.txt", "1"));
             ZipAssetSource second = new ZipAssetSource(zip("two.zip", "assets/minecraft/only-two.txt", "2"))) {
            AssetSource layered = new LayeredAssetSource(Arrays.asList(first, second));

            assertThat(text(layered, "assets/minecraft/only-two.txt")).isEqualTo("2");
            assertThat(layered.read("assets/minecraft/neither.txt")).isEmpty();
        }
    }

    @Test
    void aFolderOfDomainsServesItsFilesLikeTheAssetsFolderOfAPack() throws IOException {
        Path items = Files.createDirectories(dir.resolve("load").resolve("mymod").resolve("textures").resolve("items"));
        Files.write(items.resolve("gem.png"), "pixels".getBytes(StandardCharsets.UTF_8));
        Files.write(dir.resolve("secret.txt"), "secret".getBytes(StandardCharsets.UTF_8));
        DirectoryAssetSource source = new DirectoryAssetSource(dir.resolve("load"));

        assertThat(text(source, "assets/mymod/textures/items/gem.png")).isEqualTo("pixels");
        assertThat(source.read("assets/mymod/textures/items/nope.png")).isEmpty();
        assertThat(source.read("assets/mymod/textures/items")).as("a folder is not a file").isEmpty();
        assertThat(source.read("mymod/textures/items/gem.png")).as("only paths under assets/").isEmpty();
        assertThat(source.read("assets/")).isEmpty();
    }

    @Test
    void aFolderSourceNeverReadsOutsideItsFolder() throws IOException {
        Files.createDirectories(dir.resolve("load"));
        Files.write(dir.resolve("secret.txt"), "secret".getBytes(StandardCharsets.UTF_8));
        DirectoryAssetSource source = new DirectoryAssetSource(dir.resolve("load"));

        assertThat(source.read("assets/../secret.txt")).isEmpty();
        assertThat(source.read("assets/../../" + dir.getFileName() + "/secret.txt")).isEmpty();
        assertThat(source.read("assets/" + dir.resolve("secret.txt").toAbsolutePath())).isEmpty();
    }

    @Test
    void aMissingFolderHasNoFiles() {
        assertThat(new DirectoryAssetSource(dir.resolve("nope")).read("assets/mymod/a.png")).isEmpty();
    }

    @Test
    void theClassLoaderSourceFindsAModsResourcesOnTheClassPath() throws Exception {
        Path jar = zip("mod.jar", "assets/examplemod/textures/items/gem.png", "pixels");
        try (URLClassLoader loader = new URLClassLoader(new URL[] {jar.toUri().toURL()}, null)) {
            ClassLoaderAssetSource source = new ClassLoaderAssetSource(loader);

            assertThat(text(source, "assets/examplemod/textures/items/gem.png")).isEqualTo("pixels");
            assertThat(source.read("assets/examplemod/textures/items/nope.png")).isEmpty();
        }
    }
}
