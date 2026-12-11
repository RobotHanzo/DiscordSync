package dev.robothanzo.discordsync.core.http;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The real transport against a real HTTP server on localhost. */
class JdkHttpTransportTest {

    @TempDir
    Path dir;

    private HttpServer server;
    private String base;
    private final JdkHttpTransport transport = new JdkHttpTransport("DiscordBot (test, 1.0)");
    private final AtomicReference<byte[]> receivedBody = new AtomicReference<byte[]>();
    private final AtomicReference<String> receivedType = new AtomicReference<String>();
    private final AtomicReference<String> receivedAgent = new AtomicReference<String>();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/post", exchange -> {
            receivedBody.set(readAll(exchange.getRequestBody()));
            receivedType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            receivedAgent.set(exchange.getRequestHeaders().getFirst("User-Agent"));
            reply(exchange, 200, "ok".getBytes(StandardCharsets.UTF_8));
        });
        server.createContext("/bytes", exchange -> reply(exchange, 200, new byte[] {1, 2, 3, 4, 5, 6, 7, 8, 9, 10}));
        server.createContext("/missing", exchange -> reply(exchange, 404, "nope".getBytes(StandardCharsets.UTF_8)));
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static void reply(HttpExchange exchange, int status, byte[] body) throws IOException {
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    // ------------------------------------------------------------------ multipart

    @Test
    void multipartCarriesThePayloadAndEveryFile() throws Exception {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0, 1, 2, (byte) 255};

        HttpTransport.Response response = transport.postMultipart(base + "/post", "{\"content\":\"hi\"}",
            Arrays.asList(new HttpTransport.FilePart("item.png", "image/png", png),
                new HttpTransport.FilePart("tooltip.png", "image/png", new byte[] {9})));

        assertThat(response.status()).isEqualTo(200);
        String contentType = receivedType.get();
        assertThat(contentType).startsWith("multipart/form-data; boundary=");
        String boundary = contentType.substring(contentType.indexOf("boundary=") + "boundary=".length());
        String body = new String(receivedBody.get(), StandardCharsets.ISO_8859_1);
        assertThat(body).startsWith("--" + boundary + "\r\n").endsWith("--" + boundary + "--\r\n");
        assertThat(body).contains("Content-Disposition: form-data; name=\"payload_json\"")
            .contains("{\"content\":\"hi\"}")
            .contains("Content-Disposition: form-data; name=\"files[0]\"; filename=\"item.png\"")
            .contains("Content-Disposition: form-data; name=\"files[1]\"; filename=\"tooltip.png\"")
            .contains("Content-Type: image/png");
        assertThat(body).as("the raw bytes of the file arrive unchanged")
            .contains(new String(png, StandardCharsets.ISO_8859_1));
        assertThat(receivedAgent.get()).isEqualTo("DiscordBot (test, 1.0)");
    }

    @Test
    void aFileNameCannotInjectHeaders() throws Exception {
        transport.postMultipart(base + "/post", "{}", Collections.singletonList(
            new HttpTransport.FilePart("evil\".png\r\nX-Injected: 1", "image/png", new byte[] {1})));

        String body = new String(receivedBody.get(), StandardCharsets.ISO_8859_1);
        assertThat(body).doesNotContain("\r\nX-Injected").contains("filename=\"evil'.png  X-Injected: 1\"");
    }

    @Test
    void jsonPostsStillWork() throws Exception {
        HttpTransport.Response response = transport.postJson(base + "/post", "{\"a\":1}");

        assertThat(response.isSuccess()).isTrue();
        assertThat(response.body()).isEqualTo("ok");
        assertThat(receivedType.get()).startsWith("application/json");
        assertThat(new String(receivedBody.get(), StandardCharsets.UTF_8)).isEqualTo("{\"a\":1}");
    }

    // ------------------------------------------------------------------ get

    @Test
    void getReturnsTheBody() throws Exception {
        HttpTransport.BinaryResponse response = transport.get(base + "/bytes", 100);

        assertThat(response.isSuccess()).isTrue();
        assertThat(response.body()).containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9, 10);
    }

    @Test
    void getRefusesAResponseLargerThanTheLimit() {
        assertThatThrownBy(() -> transport.get(base + "/bytes", 5)).isInstanceOf(IOException.class)
            .hasMessageContaining("larger than the allowed");
    }

    @Test
    void anErrorStatusIsReturnedNotThrown() throws Exception {
        HttpTransport.BinaryResponse response = transport.get(base + "/missing", 100);

        assertThat(response.status()).isEqualTo(404);
        assertThat(response.isSuccess()).isFalse();
        assertThat(new String(response.body(), StandardCharsets.UTF_8)).isEqualTo("nope");
    }

    // ------------------------------------------------------------------ download

    @Test
    void downloadWritesTheFileAndCreatesParentFolders() throws Exception {
        Path target = dir.resolve("a").resolve("b").resolve("file.bin");

        int status = transport.download(base + "/bytes", target, 100);

        assertThat(status).isEqualTo(200);
        assertThat(Files.readAllBytes(target)).containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9, 10);
    }

    @Test
    void downloadWritesNothingForAnErrorStatus() throws Exception {
        Path target = dir.resolve("file.bin");

        assertThat(transport.download(base + "/missing", target, 100)).isEqualTo(404);
        assertThat(Files.exists(target)).isFalse();
    }

    @Test
    void downloadRefusesALargerFileThanAllowed() {
        assertThatThrownBy(() -> transport.download(base + "/bytes", dir.resolve("big.bin"), 5))
            .isInstanceOf(IOException.class);
    }

    @Test
    void downloadTellsHowFarItHasComeAgainstTheAnnouncedSize() throws Exception {
        java.util.List<long[]> seen = new java.util.ArrayList<long[]>();

        int status = transport.download(base + "/bytes", dir.resolve("progress.bin"), 100,
            (downloaded, total) -> seen.add(new long[] {downloaded, total}));

        assertThat(status).isEqualTo(200);
        assertThat(seen).isNotEmpty();
        long before = 0;
        for (long[] step : seen) {
            assertThat(step[0]).as("it only moves forward").isGreaterThan(before);
            assertThat(step[1]).as("the size the server announced").isEqualTo(10);
            before = step[0];
        }
        assertThat(before).as("it ends with everything").isEqualTo(10);
    }

    @Test
    void downloadTellsNothingWhenThereIsNothingToDownload() throws Exception {
        java.util.List<long[]> seen = new java.util.ArrayList<long[]>();

        assertThat(transport.download(base + "/missing", dir.resolve("none.bin"), 100,
            (downloaded, total) -> seen.add(new long[] {downloaded, total}))).isEqualTo(404);

        assertThat(seen).isEmpty();
    }

    // ------------------------------------------------------------------ safety

    @Test
    void onlyHttpAndHttpsUrlsAreEverOpened() {
        for (String url : new String[] {"file:///etc/passwd", "ftp://example.com/x", "jar:file:/x.jar!/y"}) {
            assertThatThrownBy(() -> transport.get(url, 100)).as(url).isInstanceOf(IOException.class)
                .hasMessageContaining("unsupported URL scheme");
        }
    }
}
