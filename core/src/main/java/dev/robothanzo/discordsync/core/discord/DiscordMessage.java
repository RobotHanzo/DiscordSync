package dev.robothanzo.discordsync.core.discord;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/** A chat message received from Discord, already reduced to what the bridge needs. */
public final class DiscordMessage {

    /** A file attached to the message. */
    public static final class Attachment {
        private static final Pattern READABLE_IMAGE =
            Pattern.compile(".*\\.(png|jpe?g|jpe|gif|bmp)$", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
        private static final Pattern READABLE_TYPE =
            Pattern.compile("image/(png|jpeg|gif|bmp)", Pattern.CASE_INSENSITIVE);

        private final String name;
        private final String url;
        private final String contentType;
        private final long size;

        public Attachment(String name, String url) {
            this(name, url, null, -1);
        }

        /**
         * @param contentType the MIME type Discord reports, or {@code null}
         * @param size        the size in bytes, or {@code -1} when unknown
         */
        public Attachment(String name, String url, String contentType, long size) {
            this.name = name;
            this.url = url;
            this.contentType = contentType;
            this.size = size;
        }

        public String name() {
            return name;
        }

        public String url() {
            return url;
        }

        /** The MIME type Discord reports, or {@code null}. */
        public String contentType() {
            return contentType;
        }

        /** The size in bytes, or {@code -1} when unknown. */
        public long size() {
            return size;
        }

        /**
         * Whether this is a picture the server can turn into a map: PNG, JPEG, GIF or BMP. (WebP and the like cannot be
         * decoded by Java without extra libraries, so offering them would only lead to an error.)
         */
        public boolean isMapImage() {
            if (READABLE_IMAGE.matcher(name).matches()) {
                return true;
            }
            return contentType != null && READABLE_TYPE.matcher(contentType).matches();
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
    private final boolean forwarded;
    private final List<String> extras;

    /**
     * @param authorName  the author's server nickname / display name
     * @param content     the message text with mentions and emoji already resolved to readable names
     * @param replyToName the name of the author being replied to, or {@code null}
     */
    public DiscordMessage(String channelId, String authorId, String authorName, String authorUsername, boolean bot,
                          boolean webhook, boolean self, String content, List<Attachment> attachments,
                          String replyToName) {
        this(channelId, authorId, authorName, authorUsername, bot, webhook, self, content, attachments, replyToName,
            false, Collections.<String>emptyList());
    }

    /**
     * @param forwarded whether {@code content}, {@code attachments} and {@code extras} come from a forwarded message
     *                  (Discord sends those as an empty message carrying a snapshot of the original)
     * @param extras    short descriptions of content that is not text, such as a sticker, a poll or an embed
     */
    public DiscordMessage(String channelId, String authorId, String authorName, String authorUsername, boolean bot,
                          boolean webhook, boolean self, String content, List<Attachment> attachments,
                          String replyToName, boolean forwarded, List<String> extras) {
        this.forwarded = forwarded;
        this.extras = Collections.unmodifiableList(new ArrayList<String>(extras));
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

    /** This is a forwarded message; its content is the original's. */
    public boolean isForwarded() {
        return forwarded;
    }

    /** Short descriptions of non-text content (stickers, polls, embeds), in the order they should be shown. */
    public List<String> extras() {
        return extras;
    }
}
