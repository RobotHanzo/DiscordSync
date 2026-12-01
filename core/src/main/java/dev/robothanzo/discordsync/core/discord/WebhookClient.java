package dev.robothanzo.discordsync.core.discord;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.robothanzo.discordsync.core.http.HttpTransport;
import dev.robothanzo.discordsync.core.platform.PlatformLogger;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Posts messages through a Discord webhook so each one can carry its own name and avatar (the player's head).
 *
 * <p>Delivery is strictly ordered on one worker thread and honours Discord's rate limit: a {@code 429} response
 * pauses the queue for the advertised {@code retry_after} and the message is retried.
 */
public final class WebhookClient {

    /** A message to post. */
    public static final class Message {
        private final String username;
        private final String avatarUrl;
        private final String content;
        private final Set<String> mentionUserIds;
        private final CompletableFuture<List<OutgoingMessage.Attachment>> attachments;

        public Message(String username, String avatarUrl, String content, Set<String> mentionUserIds) {
            this(username, avatarUrl, content, mentionUserIds, null);
        }

        /**
         * @param attachments pictures that are still being made, or {@code null}. The delivery thread waits for them
         *                    (a little while) instead of the caller, so messages keep their order, and posts the text
         *                    on its own if they fail or take too long.
         */
        public Message(String username, String avatarUrl, String content, Set<String> mentionUserIds,
                       CompletableFuture<List<OutgoingMessage.Attachment>> attachments) {
            this.username = username;
            this.avatarUrl = avatarUrl;
            this.content = content;
            this.mentionUserIds = mentionUserIds;
            this.attachments = attachments;
        }

        List<OutgoingMessage.Attachment> awaitAttachments() {
            if (attachments == null) {
                return Collections.<OutgoingMessage.Attachment>emptyList();
            }
            try {
                return attachments.get(ATTACHMENT_WAIT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return Collections.<OutgoingMessage.Attachment>emptyList();
            } catch (ExecutionException | TimeoutException | CancellationException e) {
                return Collections.<OutgoingMessage.Attachment>emptyList();
            }
        }
    }

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_ATTEMPTS = 4;
    private static final int MAX_QUEUED = 200;
    private static final int MAX_CONTENT = 2000;
    private static final long ATTACHMENT_WAIT_SECONDS = 10;

    private final HttpTransport http;
    private final PlatformLogger logger;
    private final ExecutorService worker;
    private final AtomicInteger queued = new AtomicInteger();

    public WebhookClient(HttpTransport http, PlatformLogger logger) {
        this.http = http;
        this.logger = logger;
        this.worker = Executors.newSingleThreadExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "DiscordSync-Webhook");
                t.setDaemon(true);
                return t;
            }
        });
    }

    /** Queues a message. The future fails when delivery was finally impossible. */
    public CompletableFuture<Void> send(final String webhookUrl, final Message message) {
        final CompletableFuture<Void> result = new CompletableFuture<Void>();
        if (queued.incrementAndGet() > MAX_QUEUED) {
            queued.decrementAndGet();
            logger.warn("Webhook queue is full (Discord is slow or unreachable); dropping a chat message.");
            result.completeExceptionally(new IOException("webhook queue full"));
            return result;
        }
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    deliver(webhookUrl, message);
                    result.complete(null);
                } catch (Exception e) {
                    result.completeExceptionally(e);
                } finally {
                    queued.decrementAndGet();
                }
            }
        });
        return result;
    }

    private void deliver(String url, Message message) throws IOException, InterruptedException {
        String body = toJson(message);
        List<HttpTransport.FilePart> files = new ArrayList<HttpTransport.FilePart>();
        for (OutgoingMessage.Attachment attachment : message.awaitAttachments()) {
            files.add(new HttpTransport.FilePart(attachment.name(), "image/png", attachment.data()));
        }
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            HttpTransport.Response response = files.isEmpty() ? http.postJson(url, body)
                : http.postMultipart(url, body, files);
            if (response.isSuccess()) {
                return;
            }
            if (response.status() == 429) {
                long waitMillis = retryAfterMillis(response);
                logger.debug("Webhook rate limited; retrying in " + waitMillis + "ms");
                Thread.sleep(waitMillis);
                continue;
            }
            if (response.status() >= 500 && attempt < MAX_ATTEMPTS) {
                Thread.sleep(500L * attempt);
                continue;
            }
            throw new IOException("Discord rejected the webhook message: HTTP " + response.status() + " "
                + abbreviate(response.body()));
        }
        throw new IOException("Discord kept rate limiting the webhook; message dropped.");
    }

    static long retryAfterMillis(HttpTransport.Response response) {
        // Discord puts the delay in the JSON body; the header is the fallback. Each is parsed on its own so a
        // body that is not JSON (a proxy's error page, say) cannot hide a perfectly good header.
        double seconds = 1.0;
        Double fromBody = retryAfterFromBody(response.body());
        if (fromBody != null) {
            seconds = fromBody;
        } else if (response.retryAfter() != null) {
            try {
                seconds = Double.parseDouble(response.retryAfter().trim());
            } catch (NumberFormatException ignored) {
                // keep the one second default
            }
        }
        // Discord sometimes answers 0; always wait at least a little and never more than 30 seconds.
        return Math.max(250L, Math.min(30_000L, (long) Math.ceil(seconds * 1000)));
    }

    private static Double retryAfterFromBody(String body) {
        try {
            JsonNode node = JSON.readTree(body);
            if (node != null && node.has("retry_after")) {
                return node.get("retry_after").asDouble(1.0);
            }
        } catch (IOException ignored) {
            // not JSON
        }
        return null;
    }

    static String toJson(Message message) {
        ObjectNode root = JSON.createObjectNode();
        root.put("content", WebhookNames.truncate(message.content, MAX_CONTENT));
        root.put("username", WebhookNames.sanitize(message.username));
        if (message.avatarUrl != null && !message.avatarUrl.isEmpty()) {
            root.put("avatar_url", message.avatarUrl);
        }
        ObjectNode allowed = root.putObject("allowed_mentions");
        allowed.putArray("parse"); // nothing: no @everyone, @here, roles or users...
        if (!message.mentionUserIds.isEmpty()) {
            ArrayNode users = allowed.putArray("users"); // ...except the explicitly resolved users
            for (String id : message.mentionUserIds) {
                users.add(id);
            }
        }
        return root.toString();
    }

    private static String abbreviate(String body) {
        return body.length() > 200 ? body.substring(0, 200) + "..." : body;
    }

    /** Stops the worker, letting queued messages finish for a moment. */
    public void shutdown() {
        worker.shutdown();
        try {
            worker.awaitTermination(3, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        worker.shutdownNow();
    }
}
