package io.github.robothanzo.discordsync.core.text;

import java.util.Locale;
import java.util.regex.Pattern;

/** Small text helpers shared by the chat bridge and the status displays. */
public final class TextUtil {

    private static final Pattern FORMAT_CODES = Pattern.compile("§[0-9a-fk-orA-FK-OR]");
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cntrl}&&[^\\n]]");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Pattern MARKDOWN = Pattern.compile("([\\\\*_~`|>#\\[\\]])");

    private TextUtil() {
    }

    /** Removes Minecraft formatting codes ({@code §c}, {@code §l}, ...) and any stray section sign. */
    public static String stripFormatting(String text) {
        return FORMAT_CODES.matcher(text).replaceAll("").replace("§", "");
    }

    /** Backslash-escapes Discord markdown so the text is displayed literally. */
    public static String escapeMarkdown(String text) {
        return MARKDOWN.matcher(text).replaceAll("\\\\$1");
    }

    /**
     * Makes Discord text safe to show as one line of Minecraft chat: no formatting codes (they would let Discord
     * users colour the server's chat), no control characters, newlines collapsed to spaces, length limited.
     */
    public static String toChatLine(String text, int maxLength) {
        String s = stripFormatting(text);
        s = CONTROL.matcher(s).replaceAll("");
        s = WHITESPACE.matcher(s).replaceAll(" ").trim();
        // "&" is only a formatting prefix in our templates, never in inserted values, so it is safe as is.
        return truncate(s, maxLength);
    }

    public static String truncate(String text, int max) {
        return text.length() <= max ? text : text.substring(0, Math.max(0, max - 1)) + "…";
    }

    /** Formats a duration as {@code 2d 3h 4m}, {@code 5m 3s} or {@code 45s}. */
    public static String formatDuration(long totalSeconds) {
        long s = Math.max(0, totalSeconds);
        long days = s / 86400;
        long hours = (s % 86400) / 3600;
        long minutes = (s % 3600) / 60;
        long seconds = s % 60;
        if (days > 0) {
            return days + "d " + hours + "h " + minutes + "m";
        }
        if (hours > 0) {
            return hours + "h " + minutes + "m";
        }
        if (minutes > 0) {
            return minutes + "m " + seconds + "s";
        }
        return seconds + "s";
    }

    /** One decimal place, or {@code ?} when the value is unknown. */
    public static String oneDecimal(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return "?";
        }
        return String.format(Locale.ROOT, "%.1f", value);
    }
}
