package io.github.robothanzo.discordsync.core.text;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Fills {@code {placeholder}} templates. Unknown placeholders are left untouched. */
public final class Templates {

    private static final char OPEN = '';
    private static final char CLOSE = '';
    private static final Pattern SENTINEL = Pattern.compile(OPEN + "(\\d+)" + CLOSE);

    private Templates() {
    }

    /** Plain string substitution, used for Discord-bound text. */
    public static String apply(String template, Map<String, String> values) {
        StringBuilder out = new StringBuilder(template.length() + 16);
        int i = 0;
        while (i < template.length()) {
            char c = template.charAt(i);
            if (c == '{') {
                int end = template.indexOf('}', i + 1);
                if (end > i) {
                    String value = values.get(template.substring(i + 1, end));
                    if (value != null) {
                        out.append(value);
                        i = end + 1;
                        continue;
                    }
                }
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    /**
     * Fills a template that uses {@code &} color codes and turns it into rich text. Color codes are only
     * honoured in the template itself: values (a Discord user's message, say) are inserted as plain text
     * styled by the surrounding template, so nobody can inject formatting through a placeholder.
     */
    public static McText render(String legacyTemplate, Map<String, String> values) {
        final List<String> inserted = new ArrayList<String>();
        // Swap each placeholder for a sentinel first so the value is never parsed for color codes.
        StringBuilder swapped = new StringBuilder(legacyTemplate.length() + 16);
        int i = 0;
        while (i < legacyTemplate.length()) {
            char c = legacyTemplate.charAt(i);
            if (c == '{') {
                int end = legacyTemplate.indexOf('}', i + 1);
                if (end > i) {
                    String value = values.get(legacyTemplate.substring(i + 1, end));
                    if (value != null) {
                        swapped.append(OPEN).append(inserted.size()).append(CLOSE);
                        inserted.add(value);
                        i = end + 1;
                        continue;
                    }
                }
            }
            swapped.append(c);
            i++;
        }

        McText parsed = McText.fromLegacy(swapped.toString());
        McText result = McText.empty();
        for (McText segment : parsed.children()) {
            Matcher m = SENTINEL.matcher(segment.text());
            int last = 0;
            while (m.find()) {
                if (m.start() > last) {
                    result.append(segment.withText(segment.text().substring(last, m.start())));
                }
                result.append(segment.withText(inserted.get(Integer.parseInt(m.group(1)))));
                last = m.end();
            }
            if (last < segment.text().length()) {
                result.append(segment.withText(segment.text().substring(last)));
            }
        }
        return result;
    }
}
