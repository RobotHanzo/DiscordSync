package dev.robothanzo.discordsync.core.discord;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * A message the bot sends. Mentions never ping anyone unless the user id is listed in
 * {@link #mentionUserIds()}; {@code @everyone}, {@code @here} and roles can never be pinged by this mod.
 */
public final class OutgoingMessage {

    /** A simple embed (the subset DiscordSync needs). */
    public static final class Embed {
        private final String title;
        private final String description;
        private final int color;
        private final List<String[]> fields = new ArrayList<String[]>();
        private String footer = "";

        public Embed(String title, String description, int color) {
            this.title = title == null ? "" : title;
            this.description = description == null ? "" : description;
            this.color = color;
        }

        public Embed field(String name, String value, boolean inline) {
            fields.add(new String[] {name, value, inline ? "1" : "0"});
            return this;
        }

        public Embed footer(String text) {
            this.footer = text == null ? "" : text;
            return this;
        }

        public String title() {
            return title;
        }

        public String description() {
            return description;
        }

        public int color() {
            return color;
        }

        public String footer() {
            return footer;
        }

        /** Each entry is {@code {name, value, "1" if inline}}. */
        public List<String[]> fields() {
            return Collections.unmodifiableList(fields);
        }
    }

    /** A file sent along with the message (a rendered picture). */
    public static final class Attachment {
        private final String name;
        private final byte[] data;

        public Attachment(String name, byte[] data) {
            this.name = name;
            this.data = data;
        }

        public String name() {
            return name;
        }

        public byte[] data() {
            return data;
        }
    }

    private final String content;
    private final Embed embed;
    private final Set<String> mentionUserIds;
    private final List<Attachment> attachments;

    private OutgoingMessage(String content, Embed embed, Set<String> mentionUserIds, List<Attachment> attachments) {
        this.content = content == null ? "" : content;
        this.embed = embed;
        this.mentionUserIds = mentionUserIds;
        this.attachments = Collections.unmodifiableList(new ArrayList<Attachment>(attachments));
    }

    public static OutgoingMessage text(String content) {
        return new OutgoingMessage(content, null, Collections.<String>emptySet(), Collections.<Attachment>emptyList());
    }

    public static OutgoingMessage text(String content, Set<String> mentionUserIds) {
        return text(content, mentionUserIds, Collections.<Attachment>emptyList());
    }

    public static OutgoingMessage text(String content, Set<String> mentionUserIds, List<Attachment> attachments) {
        return new OutgoingMessage(content, null, Collections.unmodifiableSet(new LinkedHashSet<String>(mentionUserIds)),
            attachments);
    }

    public static OutgoingMessage embed(Embed embed) {
        return new OutgoingMessage("", embed, Collections.<String>emptySet(), Collections.<Attachment>emptyList());
    }

    public String content() {
        return content;
    }

    /** May be {@code null}. */
    public Embed embed() {
        return embed;
    }

    public Set<String> mentionUserIds() {
        return mentionUserIds;
    }

    /** Files to upload with the message; usually empty. */
    public List<Attachment> attachments() {
        return attachments;
    }
}
