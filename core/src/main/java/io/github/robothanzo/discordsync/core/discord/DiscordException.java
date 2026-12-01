package io.github.robothanzo.discordsync.core.discord;

/** Connecting to or talking with Discord failed. The message is written for server admins. */
public class DiscordException extends Exception {

    private static final long serialVersionUID = 1L;

    public DiscordException(String message) {
        super(message);
    }

    public DiscordException(String message, Throwable cause) {
        super(message, cause);
    }
}
