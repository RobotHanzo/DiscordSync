package io.github.robothanzo.discordsync.core.discord;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Makes arbitrary text acceptable to Discord's webhook username rules. */
final class WebhookNames {

    private static final int MAX_USERNAME = 80;
    /** Discord rejects webhook names containing these (any case). */
    private static final Pattern FORBIDDEN = Pattern.compile("(discord|clyde|everyone)", Pattern.CASE_INSENSITIVE);
    private static final String ZERO_WIDTH_SPACE = "​";

    private WebhookNames() {
    }

    /**
     * Returns a username Discord will accept: 1-80 characters and without the substrings it forbids
     * ("discord", "clyde", "everyone"), which are broken up with an invisible character instead of rejected.
     */
    static String sanitize(String name) {
        String s = name == null ? "" : name.replace("\n", " ").replace("\r", " ").trim();
        s = s.replace("@", "@" + ZERO_WIDTH_SPACE);
        Matcher m = FORBIDDEN.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String hit = m.group();
            m.appendReplacement(sb, Matcher.quoteReplacement(hit.charAt(0) + ZERO_WIDTH_SPACE + hit.substring(1)));
        }
        m.appendTail(sb);
        s = sb.toString();
        if (s.length() > MAX_USERNAME) {
            s = s.substring(0, MAX_USERNAME);
        }
        if (s.replace(ZERO_WIDTH_SPACE, "").trim().isEmpty()) {
            return "Minecraft";
        }
        return s;
    }

    static String truncate(String text, int max) {
        String s = text == null ? "" : text;
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
