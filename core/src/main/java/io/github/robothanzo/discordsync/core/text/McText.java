package io.github.robothanzo.discordsync.core.text;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A tiny, version-neutral rich-text tree (color, style, click and hover). The core builds these; each platform
 * adapter converts them into its native chat component type. Instances are mutable while being built and must
 * not be modified after being handed to a platform.
 */
public final class McText {

    /** What happens when the player clicks the text. */
    public enum ClickAction { RUN_COMMAND, SUGGEST_COMMAND, OPEN_URL }

    private final String text;
    private McColor color;
    private boolean bold;
    private boolean italic;
    private boolean underlined;
    private boolean strikethrough;
    private boolean obfuscated;
    private ClickAction clickAction;
    private String clickValue;
    private McText hover;
    private final List<McText> extra = new ArrayList<McText>();

    private McText(String text) {
        this.text = text == null ? "" : text;
    }

    public static McText of(String text) {
        return new McText(text);
    }

    public static McText empty() {
        return new McText("");
    }

    /** Parses legacy {@code &} / section-sign formatting codes ({@code &c}, {@code &l}, {@code &r}, ...) into a tree. */
    public static McText fromLegacy(String input) {
        McText root = new McText("");
        if (input == null || input.isEmpty()) {
            return root;
        }
        McColor color = null;
        boolean bold = false;
        boolean italic = false;
        boolean underlined = false;
        boolean strike = false;
        boolean obfuscated = false;
        StringBuilder current = new StringBuilder();

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            boolean isCode = (c == '&' || c == '§') && i + 1 < input.length() && isFormatChar(input.charAt(i + 1));
            if (!isCode) {
                current.append(c);
                continue;
            }
            flush(root, current, color, bold, italic, underlined, strike, obfuscated);
            char code = Character.toLowerCase(input.charAt(++i));
            McColor parsed = McColor.byCode(code);
            if (parsed != null) {
                // A color code resets every style, exactly like the vanilla client does.
                color = parsed;
                bold = false;
                italic = false;
                underlined = false;
                strike = false;
                obfuscated = false;
            } else if (code == 'l') {
                bold = true;
            } else if (code == 'o') {
                italic = true;
            } else if (code == 'n') {
                underlined = true;
            } else if (code == 'm') {
                strike = true;
            } else if (code == 'k') {
                obfuscated = true;
            } else { // 'r'
                color = null;
                bold = false;
                italic = false;
                underlined = false;
                strike = false;
                obfuscated = false;
            }
        }
        flush(root, current, color, bold, italic, underlined, strike, obfuscated);
        return root;
    }

    private static boolean isFormatChar(char c) {
        char l = Character.toLowerCase(c);
        return McColor.byCode(l) != null || l == 'k' || l == 'l' || l == 'm' || l == 'n' || l == 'o' || l == 'r';
    }

    private static void flush(McText root, StringBuilder sb, McColor color, boolean bold, boolean italic,
                              boolean underlined, boolean strike, boolean obfuscated) {
        if (sb.length() == 0) {
            return;
        }
        McText part = new McText(sb.toString());
        part.color = color;
        part.bold = bold;
        part.italic = italic;
        part.underlined = underlined;
        part.strikethrough = strike;
        part.obfuscated = obfuscated;
        root.extra.add(part);
        sb.setLength(0);
    }

    /** A new node with different text but the same color and style (no click/hover/children). */
    public McText withText(String newText) {
        McText copy = new McText(newText);
        copy.color = color;
        copy.bold = bold;
        copy.italic = italic;
        copy.underlined = underlined;
        copy.strikethrough = strikethrough;
        copy.obfuscated = obfuscated;
        return copy;
    }

    // ---- fluent builders ----

    public McText color(McColor color) {
        this.color = color;
        return this;
    }

    public McText bold() {
        this.bold = true;
        return this;
    }

    public McText italic() {
        this.italic = true;
        return this;
    }

    public McText underlined() {
        this.underlined = true;
        return this;
    }

    public McText strikethrough() {
        this.strikethrough = true;
        return this;
    }

    public McText obfuscated() {
        this.obfuscated = true;
        return this;
    }

    public McText onClickRun(String command) {
        this.clickAction = ClickAction.RUN_COMMAND;
        this.clickValue = command;
        return this;
    }

    public McText onClickSuggest(String command) {
        this.clickAction = ClickAction.SUGGEST_COMMAND;
        this.clickValue = command;
        return this;
    }

    public McText onClickOpenUrl(String url) {
        this.clickAction = ClickAction.OPEN_URL;
        this.clickValue = url;
        return this;
    }

    public McText onHover(McText hover) {
        this.hover = hover;
        return this;
    }

    public McText onHover(String legacyText) {
        this.hover = fromLegacy(legacyText);
        return this;
    }

    public McText append(McText child) {
        this.extra.add(child);
        return this;
    }

    public McText append(String plain) {
        this.extra.add(new McText(plain));
        return this;
    }

    // ---- accessors (used by platform converters) ----

    public String text() {
        return text;
    }

    public McColor color() {
        return color;
    }

    public boolean isBold() {
        return bold;
    }

    public boolean isItalic() {
        return italic;
    }

    public boolean isUnderlined() {
        return underlined;
    }

    public boolean isStrikethrough() {
        return strikethrough;
    }

    public boolean isObfuscated() {
        return obfuscated;
    }

    public ClickAction clickAction() {
        return clickAction;
    }

    public String clickValue() {
        return clickValue;
    }

    public McText hover() {
        return hover;
    }

    public List<McText> children() {
        return Collections.unmodifiableList(extra);
    }

    /**
     * The text as a legacy string with section-sign formatting codes, for APIs that only take a plain string
     * (kick screens, for example). Click and hover events cannot be expressed and are dropped.
     */
    public String toLegacy() {
        StringBuilder sb = new StringBuilder();
        appendLegacy(sb, null, false, false, false, false, false);
        return sb.toString();
    }

    private void appendLegacy(StringBuilder sb, McColor inheritedColor, boolean inheritedBold, boolean inheritedItalic,
                              boolean inheritedUnderlined, boolean inheritedStrike, boolean inheritedObfuscated) {
        McColor effectiveColor = color != null ? color : inheritedColor;
        boolean effectiveBold = bold || inheritedBold;
        boolean effectiveItalic = italic || inheritedItalic;
        boolean effectiveUnderlined = underlined || inheritedUnderlined;
        boolean effectiveStrike = strikethrough || inheritedStrike;
        boolean effectiveObfuscated = obfuscated || inheritedObfuscated;
        if (!text.isEmpty()) {
            sb.append("§r");
            if (effectiveColor != null) {
                sb.append('§').append(effectiveColor.code());
            }
            if (effectiveBold) {
                sb.append("§l");
            }
            if (effectiveItalic) {
                sb.append("§o");
            }
            if (effectiveUnderlined) {
                sb.append("§n");
            }
            if (effectiveStrike) {
                sb.append("§m");
            }
            if (effectiveObfuscated) {
                sb.append("§k");
            }
            sb.append(text);
        }
        for (McText child : extra) {
            child.appendLegacy(sb, effectiveColor, effectiveBold, effectiveItalic, effectiveUnderlined,
                effectiveStrike, effectiveObfuscated);
        }
    }

    /** The text with every formatting stripped, suitable for consoles and logs. */
    public String toPlain() {
        StringBuilder sb = new StringBuilder();
        appendPlain(sb);
        return sb.toString();
    }

    private void appendPlain(StringBuilder sb) {
        sb.append(text);
        for (McText child : extra) {
            child.appendPlain(sb);
        }
    }

    @Override
    public String toString() {
        return toPlain();
    }
}
