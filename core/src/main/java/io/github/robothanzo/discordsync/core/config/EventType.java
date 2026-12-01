package io.github.robothanzo.discordsync.core.config;

/**
 * Every game or server event DiscordSync can announce in Discord. Each one gets an {@code events.<key>.enabled}
 * and {@code events.<key>.message} option generated from this table.
 */
public enum EventType {
    JOIN("join", ":inbox_tray: **{player}** joined the server", 0x57F287, "{player}"),
    LEAVE("leave", ":outbox_tray: **{player}** left the server", 0x99AAB5, "{player}"),
    TIMEOUT("timeout", ":hourglass: **{player}** timed out (lost connection)", 0xFEE75C, "{player}, {reason}"),
    KICK("kick", ":boot: **{player}** was kicked: {reason}", 0xED4245, "{player}, {reason}"),
    DEATH("death", ":skull: {message}", 0x2B2D31, "{player}, {message}"),
    ADVANCEMENT("advancement", ":trophy: **{player}** has made the advancement **{advancement}**", 0xF1C40F,
        "{player}, {advancement}, {description}"),
    SERVER_START("server-start", ":white_check_mark: **Server started** in {seconds}s", 0x57F287, "{seconds}"),
    SERVER_STOP("server-stop", ":octagonal_sign: **Server stopped**", 0x99AAB5, "(none)"),
    CRASH("crash", ":rotating_light: **Server crashed!** {description}", 0xED4245, "{description}, {exception}, {report}"),
    HANG("hang", ":warning: **Server is not responding** (no tick for {seconds}s)", 0xFEE75C, "{seconds}"),
    RECOVER("recover", ":green_circle: **Server recovered** after {seconds}s", 0x57F287, "{seconds}"),
    UNCLEAN_SHUTDOWN("unclean-shutdown",
        ":warning: The server did not shut down cleanly last time (crash, kill or power loss).", 0xFEE75C, "(none)");

    private final String key;
    private final String defaultMessage;
    private final int color;
    private final String placeholders;

    EventType(String key, String defaultMessage, int color, String placeholders) {
        this.key = key;
        this.defaultMessage = defaultMessage;
        this.color = color;
        this.placeholders = placeholders;
    }

    /** The kebab-case key used in the config path, e.g. {@code server-start}. */
    public String key() {
        return key;
    }

    public String defaultMessage() {
        return defaultMessage;
    }

    /** RGB color used when events are sent as embeds. */
    public int color() {
        return color;
    }

    /** Placeholders available in this event's message, for documentation. */
    public String placeholders() {
        return placeholders;
    }
}
