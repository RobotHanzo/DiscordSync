package dev.robothanzo.discordsync.core.assets;

import dev.robothanzo.discordsync.core.testsupport.FakeHttp;
import dev.robothanzo.discordsync.core.testsupport.RecordingLogger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ClientJarDownloaderTest {

    private static final String VERSION_URL = "https://piston-meta.mojang.com/v1/packages/abc/1.7.10.json";
    private static final String JAR_URL = "https://launcher.mojang.com/v1/objects/def/client.jar";

    @TempDir
    Path dir;

    private FakeHttp http;
    private RecordingLogger log;
    private byte[] jar;

    @BeforeEach
    void setUp() throws Exception {
        http = new FakeHttp();
        log = new RecordingLogger();
        jar = zipWith("assets/minecraft/textures/font/ascii.png", new byte[] {1, 2, 3});
        publish(sha1(jar), JAR_URL, VERSION_URL);
        http.serve(JAR_URL, jar);
    }

    private void publish(String sha1, String jarUrl, String versionUrl) {
        http.serve(ClientJarDownloader.MANIFEST_URL,
            "{\"versions\":[{\"id\":\"1.8\",\"url\":\"x\"},{\"id\":\"1.7.10\",\"url\":\"" + versionUrl + "\"}]}");
        http.serve(versionUrl, "{\"downloads\":{\"client\":{\"sha1\":\"" + sha1 + "\",\"size\":" + jar.length
            + ",\"url\":\"" + jarUrl + "\"}}}");
    }

    private static byte[] zipWith(String name, byte[] content) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry(name));
            zip.write(content);
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }

    private static String sha1(byte[] data) throws Exception {
        StringBuilder hex = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-1").digest(data)) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }

    @Test
    void downloadsTheJarVerifiesItAndKeepsIt() throws Exception {
        Path result = ClientJarDownloader.ensure("1.7.10", dir, http, log);

        assertThat(result).isEqualTo(dir.resolve("client-1.7.10.jar"));
        assertThat(Files.readAllBytes(result)).isEqualTo(jar);
        assertThat(Files.exists(dir.resolve("client-1.7.10.jar.part"))).as("no partial file is left").isFalse();
        assertThat(log.anyContains("Downloading the Minecraft 1.7.10 client")).isTrue();
    }

    @Test
    void aJarThatIsAlreadyThereIsNotDownloadedAgain() throws Exception {
        ClientJarDownloader.ensure("1.7.10", dir, http, log);
        http.gets.clear();

        ClientJarDownloader.ensure("1.7.10", dir, http, log);

        assertThat(http.gets).isEmpty();
    }

    @Test
    void aCorruptLeftoverIsReplaced() throws Exception {
        Files.write(dir.resolve("client-1.7.10.jar"), "garbage".getBytes(StandardCharsets.UTF_8));

        Path result = ClientJarDownloader.ensure("1.7.10", dir, http, log);

        assertThat(Files.readAllBytes(result)).isEqualTo(jar);
    }

    @Test
    void aWrongChecksumIsRejectedAndNothingIsKept() throws Exception {
        publish("0000000000000000000000000000000000000000", JAR_URL, VERSION_URL);

        assertThatThrownBy(() -> ClientJarDownloader.ensure("1.7.10", dir, http, log))
            .isInstanceOf(IOException.class).hasMessageContaining("checksum");
        assertThat(Files.exists(dir.resolve("client-1.7.10.jar"))).isFalse();
        assertThat(Files.exists(dir.resolve("client-1.7.10.jar.part"))).isFalse();
    }

    @Test
    void aVersionMojangDoesNotListIsAnError() {
        assertThatThrownBy(() -> ClientJarDownloader.ensure("9.9.9", dir, http, log))
            .isInstanceOf(IOException.class).hasMessageContaining("does not list Minecraft 9.9.9");
    }

    @Test
    void metadataPointingAtAnotherHostIsRefused() throws Exception {
        publish(sha1(jar), "https://evil.example.com/client.jar", VERSION_URL);

        assertThatThrownBy(() -> ClientJarDownloader.ensure("1.7.10", dir, http, log))
            .isInstanceOf(IOException.class).hasMessageContaining("refusing to download from evil.example.com");
    }

    @Test
    void plainHttpIsRefusedEvenOnMojangsHost() throws Exception {
        publish(sha1(jar), "http://launcher.mojang.com/client.jar", VERSION_URL);

        assertThatThrownBy(() -> ClientJarDownloader.ensure("1.7.10", dir, http, log))
            .isInstanceOf(IOException.class).hasMessageContaining("refusing");
    }

    @Test
    void aVersionNameCannotEscapeTheDirectory() {
        assertThatThrownBy(() -> ClientJarDownloader.ensure("../../evil", dir, http, log))
            .isInstanceOf(IOException.class).hasMessageContaining("unexpected Minecraft version");
        assertThat(http.gets).isEmpty();
    }

    @Test
    void aFailingServerGivesAnActionableError() {
        http.resources.clear();

        assertThatThrownBy(() -> ClientJarDownloader.ensure("1.7.10", dir, http, log))
            .isInstanceOf(IOException.class).hasMessageContaining("HTTP 404");
    }
}
