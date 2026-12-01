package io.github.robothanzo.discordsync.core.text;

/** The 16 classic Minecraft chat colors. Valid on every Minecraft version DiscordSync targets. */
public enum McColor {
    BLACK('0'), DARK_BLUE('1'), DARK_GREEN('2'), DARK_AQUA('3'),
    DARK_RED('4'), DARK_PURPLE('5'), GOLD('6'), GRAY('7'),
    DARK_GRAY('8'), BLUE('9'), GREEN('a'), AQUA('b'),
    RED('c'), LIGHT_PURPLE('d'), YELLOW('e'), WHITE('f');

    private final char code;

    McColor(char code) {
        this.code = code;
    }

    public char code() {
        return code;
    }

    /** Looks a color up by its legacy code character (case-insensitive); {@code null} if it is not a color code. */
    public static McColor byCode(char c) {
        char lower = Character.toLowerCase(c);
        for (McColor color : values()) {
            if (color.code == lower) {
                return color;
            }
        }
        return null;
    }
}
