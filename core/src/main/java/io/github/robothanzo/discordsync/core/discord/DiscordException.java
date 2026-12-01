package io.github.robothanzo.discordsync.core.discord;

/** Connecting to or talking with Discord failed. The message is written for server admins. */
public class DiscordException extends Exception {

    private static final long serialVersionUID = 1L;

    private final boolean retryable;

    public DiscordException(String message) {
        this(message, null, true);
    }

    public DiscordException(String message, Throwable cause) {
        this(message, cause, true);
    }

    private DiscordException(String message, Throwable cause, boolean retryable) {
        super(message, cause);
        this.retryable = retryable;
    }

    /** A failure that retrying cannot fix (wrong token, missing intent): the admin has to change something. */
    public static DiscordException fatal(String message, Throwable cause) {
        return new DiscordException(message, cause, false);
    }

    /** Whether trying again later may succeed (network trouble, timeouts). */
    public boolean isRetryable() {
        return retryable;
    }
}
