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
import java.util.Collections;
import java.util.Optional;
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

    // ------------------------------------------------------------------ reading with a limit

    /** A zip with one entry of {@code size} zero bytes (which the ZIP stores in a few KB), in a file of its own. */
    private Path zipOfZeros(String name, String entry, int size) throws IOException {
        Path file = dir.resolve(name);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            out.putNextEntry(new ZipEntry(entry));
            byte[] chunk = new byte[64 * 1024];
            for (int written = 0; written < size; written += chunk.length) {
                out.write(chunk, 0, Math.min(chunk.length, size - written));
            }
            out.closeEntry();
        }
        Files.write(file, bytes.toByteArray());
        return file;
    }

    /** The same zip with the size that its central directory gives the entry changed, as a hostile pack would. */
    private static void claimSize(Path zip, int claimed) throws IOException {
        byte[] bytes = Files.readAllBytes(zip);
        for (int i = 0; i + 28 < bytes.length; i++) {
            if (bytes[i] == 0x50 && bytes[i + 1] == 0x4b && bytes[i + 2] == 0x01 && bytes[i + 3] == 0x02) {
                for (int b = 0; b < 4; b++) {
                    bytes[i + 24 + b] = (byte) (claimed >>> 8 * b); // the uncompressed size
                }
            }
        }
        Files.write(zip, bytes);
    }

    @Test
    void aLimitedReadOfAZipEntryGivesTheWholeFileWhenItFitsAndOnlyAByteTooMuchWhenItDoesNot() throws Exception {
        try (ZipAssetSource source = new ZipAssetSource(zip("pack.zip", "assets/minecraft/a.txt", "hello"))) {
            assertThat(source.read("assets/minecraft/a.txt", 5).map(String::new)).contains("hello");
            assertThat(source.read("assets/minecraft/a.txt", 100).map(String::new)).contains("hello");
            assertThat(source.read("assets/minecraft/a.txt", 4).map(String::new)).as("the first limit + 1 bytes")
                .contains("hello");
            assertThat(source.read("assets/minecraft/a.txt", 3).map(String::new)).contains("hell");
            assertThat(source.read("assets/minecraft/missing.txt", 3)).isEmpty();
            assertThat(source.read("assets/minecraft/dir/", 3)).isEmpty();
        }
    }

    @Test
    void aLimitedReadNeverInflatesMoreThanTheLimitEvenWhenTheZipLiesAboutTheSize() throws Exception {
        int big = 64 * 1024 * 1024; // more than any source hands out
        Path honest = zipOfZeros("honest.zip", "assets/minecraft/bomb.bin", big);
        Path liar = zipOfZeros("liar.zip", "assets/minecraft/bomb.bin", big);
        claimSize(liar, 10);
        try (ZipAssetSource source = new ZipAssetSource(honest); ZipAssetSource lying = new ZipAssetSource(liar)) {
            assertThat(source.read("assets/minecraft/bomb.bin")).as("the ordinary read refuses it").isEmpty();
            assertThat(source.read("assets/minecraft/bomb.bin", 1000).get()).hasSize(1001);
            assertThat(lying.read("assets/minecraft/bomb.bin")).as("claimed 10 bytes, but the ordinary read is capped too")
                .isEmpty();
            assertThat(lying.read("assets/minecraft/bomb.bin", 1000).get()).as("not 10 bytes, and not 64 MiB").hasSize(1001);
            assertThat(lying.read("assets/minecraft/bomb.bin", AssetSource.MAX_FILE_BYTES).get())
                .hasSize(AssetSource.MAX_FILE_BYTES + 1);
        }
    }

    @Test
    void aLimitedReadOfAFolderOrClassPathFileReadsOnlyTheLimit() throws Exception {
        Path items = Files.createDirectories(dir.resolve("load").resolve("mymod"));
        Files.write(items.resolve("a.txt"), "hello".getBytes(StandardCharsets.UTF_8));
        Files.write(items.resolve("big.bin"), new byte[300_000]);
        DirectoryAssetSource folder = new DirectoryAssetSource(dir.resolve("load"));

        assertThat(folder.read("assets/mymod/a.txt", 5).map(String::new)).contains("hello");
        assertThat(folder.read("assets/mymod/big.bin", 1000).get()).hasSize(1001);
        assertThat(folder.read("assets/mymod/nope.txt", 5)).isEmpty();
        assertThat(folder.read("assets/../secret.txt", 5)).isEmpty();

        Path jar = zipOfZeros("mod.jar", "assets/examplemod/big.bin", 300_000);
        try (URLClassLoader loader = new URLClassLoader(new URL[] {jar.toUri().toURL()}, null)) {
            ClassLoaderAssetSource source = new ClassLoaderAssetSource(loader);

            assertThat(source.read("assets/examplemod/big.bin", 1000).get()).hasSize(1001);
            assertThat(source.read("assets/examplemod/big.bin", 400_000).get()).hasSize(300_000);
            assertThat(source.read("assets/examplemod/nope.bin", 5)).isEmpty();
        }
    }

    @Test
    void layersPassTheLimitOnAndASourceWithoutALimitedReadIsCutAfterwards() {
        final java.util.List<Integer> limits = new java.util.ArrayList<Integer>();
        AssetSource limited = new AssetSource() {
            @Override
            public Optional<byte[]> read(String path) {
                throw new AssertionError("the limit must be passed on");
            }

            @Override
            public Optional<byte[]> read(String path, int limit) {
                limits.add(limit);
                return path.equals("a") ? Optional.of(new byte[limit + 1]) : Optional.<byte[]>empty();
            }
        };
        AssetSource plain = new AssetSource() {
            @Override
            public Optional<byte[]> read(String path) {
                return path.equals("b") ? Optional.of(new byte[50]) : Optional.<byte[]>empty();
            }
        };
        LayeredAssetSource layered = new LayeredAssetSource(Arrays.asList(limited, plain));

        assertThat(layered.read("a", 7).get()).hasSize(8);
        assertThat(limits).containsExactly(7);
        assertThat(layered.read("b", 7).get()).as("the default read cuts what it got to limit + 1").hasSize(8);
        assertThat(layered.read("b", 80).get()).hasSize(50);
        assertThat(layered.read("c", 7)).isEmpty();
        assertThat(new LayeredAssetSource(Collections.<AssetSource>emptyList()).read("a", 7)).isEmpty();
    }
}
