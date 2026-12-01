package io.github.robothanzo.discordsync.core.discord;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A chat message received from Discord, already reduced to what the bridge needs. */
public final class DiscordMessage {

    /** A file attached to the message. */
    public static final class Attachment {
        private final String name;
        private final String url;

        public Attachment(String name, String url) {
            this.name = name;
            this.url = url;
        }

        public String name() {
            return name;
        }

        public String url() {
            return url;
        }
    }

    private final String channelId;
    private final String authorId;
    private final String authorName;
    private final String authorUsername;
    private final boolean bot;
    private final boolean webhook;
    private final boolean self;
    private final String content;
    private final List<Attachment> attachments;
    private final String replyToName;

    /**
     * @param authorName  the author's server nickname / display name
     * @param content     the message text with mentions and emoji already resolved to readable names
     * @param replyToName the name of the author being replied to, or {@code null}
     */
    public DiscordMessage(String channelId, String authorId, String authorName, String authorUsername, boolean bot,
                          boolean webhook, boolean self, String content, List<Attachment> attachments,
                          String replyToName) {
        this.channelId = channelId;
        this.authorId = authorId;
        this.authorName = authorName;
        this.authorUsername = authorUsername;
        this.bot = bot;
        this.webhook = webhook;
        this.self = self;
        this.content = content == null ? "" : content;
        this.attachments = Collections.unmodifiableList(new ArrayList<Attachment>(attachments));
        this.replyToName = replyToName;
    }

    public String channelId() {
        return channelId;
    }

    public String authorId() {
        return authorId;
    }

    public String authorName() {
        return authorName;
    }

    public String authorUsername() {
        return authorUsername;
    }

    /** The author is a bot account. */
    public boolean isBot() {
        return bot;
    }

    /** The message was posted by a webhook. */
    public boolean isWebhook() {
        return webhook;
    }

    /** The message was posted by this very bot. */
    public boolean isSelf() {
        return self;
    }

    public String content() {
        return content;
    }

    public List<Attachment> attachments() {
        return attachments;
    }

    /** Who this message replies to, or {@code null}. */
    public String replyToName() {
        return replyToName;
    }
}
