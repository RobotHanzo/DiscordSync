package io.github.robothanzo.discordsync.core.discord;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.robothanzo.discordsync.core.http.HttpTransport;
import io.github.robothanzo.discordsync.core.platform.PlatformLogger;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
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

        public Message(String username, String avatarUrl, String content, Set<String> mentionUserIds) {
            this.username = username;
            this.avatarUrl = avatarUrl;
            this.content = content;
            this.mentionUserIds = mentionUserIds;
        }
    }

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_ATTEMPTS = 4;
    private static final int MAX_QUEUED = 200;
    private static final int MAX_CONTENT = 2000;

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
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            HttpTransport.Response response = http.postJson(url, body);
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
        double seconds = 1.0;
        try {
            JsonNode node = JSON.readTree(response.body());
            if (node != null && node.has("retry_after")) {
                seconds = node.get("retry_after").asDouble(1.0);
            } else if (response.retryAfter() != null) {
                seconds = Double.parseDouble(response.retryAfter());
            }
        } catch (IOException | NumberFormatException e) {
            // fall back to one second
        }
        // Discord sometimes answers 0; always wait at least a little and never more than 30 seconds.
        return Math.max(250L, Math.min(30_000L, (long) Math.ceil(seconds * 1000)));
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
