package io.github.robothanzo.discordsync.core.platform;

import java.util.Locale;

/** Why a player left, classified from whatever the platform could extract from the connection. */
public final class DisconnectInfo {

    public enum Kind {
        /** The player left on their own (menu quit, closed the game). */
        QUIT,
        /** The connection timed out. */
        TIMEOUT,
        /** The server kicked or banned the player. */
        KICKED,
        /** The connection broke for another reason (network error, overflow, ...). */
        LOST
    }

    private final Kind kind;
    private final String reason;

    public DisconnectInfo(Kind kind, String reason) {
        this.kind = kind;
        this.reason = reason == null ? "" : reason;
    }

    public static DisconnectInfo quit() {
        return new DisconnectInfo(Kind.QUIT, "");
    }

    public Kind kind() {
        return kind;
    }

    /** The human readable reason; may be empty. */
    public String reason() {
        return reason;
    }

    /**
     * Classifies a disconnect from the connection's termination message.
     *
     * @param translationKey the message's translation key when it was a translatable component, else {@code null}
     * @param text           the message as plain text (translated if possible); may be empty
     */
    public static DisconnectInfo classify(String translationKey, String text) {
        String key = translationKey == null ? "" : translationKey.toLowerCase(Locale.ROOT);
        String plain = text == null ? "" : text.trim();
        String lower = plain.toLowerCase(Locale.ROOT);

        if (key.contains("timeout") || lower.contains("timed out") || lower.contains("timeout")) {
            return new DisconnectInfo(Kind.TIMEOUT, plain);
        }
        // Vanilla 1.7.10 reports a normal client quit as "End of stream" and the menu button as "Quitting".
        if (key.contains("quitting") || key.contains("endofstream")
            || lower.equals("disconnected") || lower.equals("quitting") || lower.equals("end of stream")) {
            return new DisconnectInfo(Kind.QUIT, plain);
        }
        if (key.startsWith("multiplayer.disconnect") || key.contains("kicked") || key.contains("banned")) {
            return new DisconnectInfo(Kind.KICKED, plain);
        }
        if (key.startsWith("disconnect.")) { // lost, overflow, genericReason, spam, ...
            return new DisconnectInfo(Kind.LOST, plain);
        }
        if (lower.isEmpty()) {
            return new DisconnectInfo(Kind.QUIT, "");
        }
        // A plain-text (non translatable) message is what kickPlayerFromServer(reason) produces.
        return new DisconnectInfo(Kind.KICKED, plain);
    }
}
