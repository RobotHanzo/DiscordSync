package dev.robothanzo.discordsync.core.discord;

import dev.robothanzo.discordsync.core.testsupport.FakeHttp;
import dev.robothanzo.discordsync.core.testsupport.RecordingLogger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

class WebhookClientAttachmentsTest {

    private static final String URL = "https://discord.com/api/webhooks/1/token";

    private FakeHttp http;
    private WebhookClient client;

    @BeforeEach
    void setUp() {
        http = new FakeHttp();
        client = new WebhookClient(http, new RecordingLogger());
    }

    @AfterEach
    void tearDown() {
        client.shutdown();
    }

    private static WebhookClient.Message message(CompletableFuture<List<OutgoingMessage.Attachment>> pictures) {
        return new WebhookClient.Message("Steve", null, "look", Collections.<String>emptySet(), pictures);
    }

    @Test
    void aMessageWithPicturesIsUploadedAsMultipart() throws Exception {
        CompletableFuture<List<OutgoingMessage.Attachment>> pictures = CompletableFuture.completedFuture(
            Arrays.asList(new OutgoingMessage.Attachment("item.png", new byte[] {1, 2}),
                new OutgoingMessage.Attachment("tooltip.png", new byte[] {3})));

        client.send(URL, message(pictures)).get();

        assertThat(http.requests).hasSize(1);
        assertThat(http.requests.get(0).files).extracting(f -> f.fileName()).containsExactly("item.png", "tooltip.png");
        assertThat(http.requests.get(0).files.get(0).contentType()).isEqualTo("image/png");
        assertThat(http.requests.get(0).json).contains("\"content\":\"look\"").contains("allowed_mentions");
    }

    @Test
    void aMessageWithoutPicturesIsPlainJson() throws Exception {
        client.send(URL, message(null)).get();
        client.send(URL, message(CompletableFuture.completedFuture(
            Collections.<OutgoingMessage.Attachment>emptyList()))).get();

        assertThat(http.requests).hasSize(2);
        assertThat(http.requests.get(0).files).isEmpty();
        assertThat(http.requests.get(1).files).isEmpty();
    }

    @Test
    void picturesThatFailedAreLeftOutAndTheTextStillGoesOut() throws Exception {
        CompletableFuture<List<OutgoingMessage.Attachment>> failed = new CompletableFuture<List<OutgoingMessage.Attachment>>();
        failed.completeExceptionally(new IllegalStateException("render crashed"));

        client.send(URL, message(failed)).get();

        assertThat(http.requests).hasSize(1);
        assertThat(http.requests.get(0).files).isEmpty();
        assertThat(http.requests.get(0).json).contains("look");
    }

    @Test
    void theQueueWaitsForPicturesSoMessagesKeepTheirOrder() throws Exception {
        CompletableFuture<List<OutgoingMessage.Attachment>> slow = new CompletableFuture<List<OutgoingMessage.Attachment>>();
        CompletableFuture<Void> first = client.send(URL, message(slow));
        CompletableFuture<Void> second = client.send(URL,
            new WebhookClient.Message("Steve", null, "second", Collections.<String>emptySet()));

        Thread.sleep(200);
        assertThat(http.requests).as("the second message must not overtake the first").isEmpty();

        slow.complete(Collections.singletonList(new OutgoingMessage.Attachment("item.png", new byte[] {1})));
        first.get();
        second.get();

        assertThat(http.requests).hasSize(2);
        assertThat(http.requests.get(0).json).contains("look");
        assertThat(http.requests.get(0).files).hasSize(1);
        assertThat(http.requests.get(1).json).contains("second");
    }

    @Test
    void aRejectedUploadFailsTheFutureSoTheBridgeCanFallBack() throws Exception {
        http.status = 400;
        http.responseBody = "{\"message\":\"Invalid Form Body\"}";
        CompletableFuture<List<OutgoingMessage.Attachment>> pictures = CompletableFuture.completedFuture(
            Collections.singletonList(new OutgoingMessage.Attachment("item.png", new byte[] {1})));

        CompletableFuture<Void> sent = client.send(URL, message(pictures));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> sent.get())
            .hasRootCauseMessage("Discord rejected the webhook message: HTTP 400 {\"message\":\"Invalid Form Body\"}");
    }
}
