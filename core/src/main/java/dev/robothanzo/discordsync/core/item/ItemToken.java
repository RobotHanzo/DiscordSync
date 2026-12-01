package dev.robothanzo.discordsync.core.item;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the {@code [item]} token (or whatever the admin configured) in a chat line. Matching ignores case, and the
 * token is matched literally, so a token such as {@code [i]} or {@code :item:} needs no escaping.
 */
public final class ItemToken {

    private ItemToken() {
    }

    private static Pattern pattern(String token) {
        return Pattern.compile(Pattern.quote(token), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    /** Whether the text contains the token. An empty token never matches. */
    public static boolean contains(String text, String token) {
        return !token.isEmpty() && pattern(token).matcher(text).find();
    }

    /** Replaces every occurrence of the token with {@code replacement} (taken literally). */
    public static String replace(String text, String token, String replacement) {
        if (token.isEmpty()) {
            return text;
        }
        return pattern(token).matcher(text).replaceAll(Matcher.quoteReplacement(replacement));
    }

    /**
     * Cuts the text at every token. {@code "a [item] b [item]"} gives {@code ["a ", " b ", ""]}: one more piece than
     * there are tokens, so a caller can put the item between consecutive pieces.
     */
    public static List<String> split(String text, String token) {
        List<String> pieces = new ArrayList<String>();
        if (token.isEmpty()) {
            pieces.add(text);
            return pieces;
        }
        Matcher m = pattern(token).matcher(text);
        int last = 0;
        while (m.find()) {
            pieces.add(text.substring(last, m.start()));
            last = m.end();
        }
        pieces.add(text.substring(last));
        return pieces;
    }
}
