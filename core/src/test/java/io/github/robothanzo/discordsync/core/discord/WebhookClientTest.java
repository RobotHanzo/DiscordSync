package io.github.robothanzo.discordsync.core.discord;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.robothanzo.discordsync.core.http.JdkHttpTransport;
import io.github.robothanzo.discordsync.core.testsupport.RecordingLogger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Talks to a real HTTP server on localhost through the real transport. */
class WebhookClientTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private HttpServer server;
    private String url;
    private WebhookClient client;
    private final List<JsonNode> bodies = new CopyOnWriteArrayList<JsonNode>();
    private final List<String> userAgents = new CopyOnWriteArrayList<String>();
    private final AtomicInteger requests = new AtomicInteger();
    private volatile Responder responder = new Responder() {
        @Override
        public void respond(HttpExchange exchange, int attempt) throws IOException {
            reply(exchange, 204, "");
        }
    };

    private interface Responder {
        void respond(HttpExchange exchange, int attempt) throws IOException;
    }

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/webhooks/1/token", exchange -> {
            int attempt = requests.incrementAndGet();
            bodies.add(JSON.readTree(read(exchange.getRequestBody())));
            userAgents.add(exchange.getRequestHeaders().getFirst("User-Agent"));
            responder.respond(exchange, attempt);
        });
        server.start();
        url = "http://127.0.0.1:" + server.getAddress().getPort() + "/api/webhooks/1/token";
        client = new WebhookClient(new JdkHttpTransport("DiscordBot (test, 1.0)"), new RecordingLogger());
    }

    @AfterEach
    void stop() {
        client.shutdown();
        server.stop(0);
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static void reply(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            exchange.getResponseBody().write(bytes);
        }
        exchange.close();
    }

    private static WebhookClient.Message message(String name, String content) {
        return new WebhookClient.Message(name, "https://mc-heads.net/avatar/abc/128", content,
            Collections.<String>emptySet());
    }

    @Test
    void postsTheUsernameAvatarAndContentAsJson() throws Exception {
        client.send(url, message("Steve", "hello world")).get(5, TimeUnit.SECONDS);

        JsonNode body = bodies.get(0);
        assertThat(body.get("username").asText()).isEqualTo("Steve");
        assertThat(body.get("avatar_url").asText()).isEqualTo("https://mc-heads.net/avatar/abc/128");
        assertThat(body.get("content").asText()).isEqualTo("hello world");
        assertThat(userAgents.get(0)).isEqualTo("DiscordBot (test, 1.0)");
    }

    @Test
    void nobodyIsPingedUnlessExplicitlyResolved() throws Exception {
        client.send(url, message("Steve", "@everyone @here <@&123> hi")).get(5, TimeUnit.SECONDS);

        JsonNode mentions = bodies.get(0).get("allowed_mentions");
        assertThat(mentions.get("parse")).as("an empty parse list means nothing can ping").isEmpty();
        assertThat(mentions.has("users")).isFalse();
    }

    @Test
    void explicitlyResolvedUsersMayBePinged() throws Exception {
        WebhookClient.Message m = new WebhookClient.Message("Steve", null, "hi <@111111111111111111>",
            Collections.singleton("111111111111111111"));

        client.send(url, m).get(5, TimeUnit.SECONDS);

        JsonNode mentions = bodies.get(0).get("allowed_mentions");
        assertThat(mentions.get("parse")).isEmpty();
        assertThat(mentions.get("users")).hasSize(1);
        assertThat(mentions.get("users").get(0).asText()).isEqualTo("111111111111111111");
        assertThat(bodies.get(0).has("avatar_url")).as("no avatar when none is given").isFalse();
    }

    @Test
    void usernamesDiscordRejectsAreMadeAcceptable() throws Exception {
        client.send(url, message("DiscordFan", "x")).get(5, TimeUnit.SECONDS);

        String sent = bodies.get(0).get("username").asText();
        assertThat(sent.toLowerCase()).doesNotContain("discord");
        assertThat(sent.replace("​", "")).isEqualTo("DiscordFan");
    }

    @Test
    void overlongContentIsTruncatedToDiscordsLimit() throws Exception {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 2500; i++) {
            sb.append('a');
        }

        client.send(url, message("Steve", sb.toString())).get(5, TimeUnit.SECONDS);

        assertThat(bodies.get(0).get("content").asText()).hasSize(2000).endsWith("…");
    }

    @Test
    void messagesAreDeliveredInOrder() throws Exception {
        List<CompletableFuture<Void>> futures = new ArrayList<CompletableFuture<Void>>();
        for (int i = 0; i < 25; i++) {
            futures.add(client.send(url, message("Steve", "m" + i)));
        }
        for (CompletableFuture<Void> future : futures) {
            future.get(10, TimeUnit.SECONDS);
        }

        for (int i = 0; i < 25; i++) {
            assertThat(bodies.get(i).get("content").asText()).isEqualTo("m" + i);
        }
    }

    @Test
    void rateLimitedRequestsAreRetriedAfterTheAdvertisedDelay() throws Exception {
        responder = new Responder() {
            @Override
            public void respond(HttpExchange exchange, int attempt) throws IOException {
                if (attempt == 1) {
                    reply(exchange, 429, "{\"message\":\"You are being rate limited.\",\"retry_after\":0.4,\"global\":false}");
                } else {
                    reply(exchange, 204, "");
                }
            }
        };

        long start = System.nanoTime();
        client.send(url, message("Steve", "limited")).get(10, TimeUnit.SECONDS);
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        assertThat(requests.get()).isEqualTo(2);
        assertThat(elapsedMs).as("it waited for retry_after").isGreaterThanOrEqualTo(350);
        assertThat(bodies.get(1).get("content").asText()).isEqualTo("limited");
    }

    @Test
    void aRateLimitPausesTheWholeQueueSoOrderIsKept() throws Exception {
        responder = new Responder() {
            @Override
            public void respond(HttpExchange exchange, int attempt) throws IOException {
                reply(exchange, attempt == 1 ? 429 : 204, attempt == 1 ? "{\"retry_after\":0.3}" : "");
            }
        };

        CompletableFuture<Void> first = client.send(url, message("Steve", "first"));
        CompletableFuture<Void> second = client.send(url, message("Steve", "second"));
        first.get(10, TimeUnit.SECONDS);
        second.get(10, TimeUnit.SECONDS);

        assertThat(bodies.get(1).get("content").asText()).isEqualTo("first");
        assertThat(bodies.get(2).get("content").asText()).isEqualTo("second");
    }

    @Test
    void serverErrorsAreRetriedThenSucceed() throws Exception {
        responder = new Responder() {
            @Override
            public void respond(HttpExchange exchange, int attempt) throws IOException {
                reply(exchange, attempt < 3 ? 502 : 204, "");
            }
        };

        client.send(url, message("Steve", "flaky")).get(10, TimeUnit.SECONDS);

        assertThat(requests.get()).isEqualTo(3);
    }

    @Test
    void clientErrorsFailTheFutureWithDiscordsExplanation() {
        responder = new Responder() {
            @Override
            public void respond(HttpExchange exchange, int attempt) throws IOException {
                reply(exchange, 404, "{\"message\":\"Unknown Webhook\",\"code\":10015}");
            }
        };

        CompletableFuture<Void> future = client.send(url, message("Steve", "x"));

        assertThatThrownBy(() -> future.get(5, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
            .hasRootCauseInstanceOf(IOException.class)
            .hasMessageContaining("HTTP 404").hasMessageContaining("Unknown Webhook");
        assertThat(requests.get()).as("4xx other than 429 is not retried").isEqualTo(1);
    }

    @Test
    void anUnreachableServerFailsTheFutureWithoutHanging() {
        client.shutdown();
        client = new WebhookClient(new JdkHttpTransport("x"), new RecordingLogger());
        CompletableFuture<Void> future = client.send("http://127.0.0.1:1/api/webhooks/1/token", message("Steve", "x"));

        assertThatThrownBy(() -> future.get(15, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class);
    }

    @Test
    void retryAfterIsReadFromTheBodyThenTheHeaderAndAlwaysBounded() {
        assertThat(WebhookClient.retryAfterMillis(new io.github.robothanzo.discordsync.core.http.HttpTransport.Response(
            429, "{\"retry_after\": 1.5}", null))).isEqualTo(1500);
        assertThat(WebhookClient.retryAfterMillis(new io.github.robothanzo.discordsync.core.http.HttpTransport.Response(
            429, "not json", "2"))).isEqualTo(2000);
        assertThat(WebhookClient.retryAfterMillis(new io.github.robothanzo.discordsync.core.http.HttpTransport.Response(
            429, "{\"retry_after\": 0}", null))).as("never a busy loop").isEqualTo(250);
        assertThat(WebhookClient.retryAfterMillis(new io.github.robothanzo.discordsync.core.http.HttpTransport.Response(
            429, "{\"retry_after\": 9999}", null))).as("never stalls chat for long").isEqualTo(30_000);
        assertThat(WebhookClient.retryAfterMillis(new io.github.robothanzo.discordsync.core.http.HttpTransport.Response(
            429, "", null))).isEqualTo(1000);
    }
}
