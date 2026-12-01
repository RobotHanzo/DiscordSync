package dev.robothanzo.discordsync.core.text;

/** The 16 classic Minecraft chat colors. Valid on every Minecraft version DiscordSync targets. */
public enum McColor {
    BLACK('0', 0x000000), DARK_BLUE('1', 0x0000AA), DARK_GREEN('2', 0x00AA00), DARK_AQUA('3', 0x00AAAA),
    DARK_RED('4', 0xAA0000), DARK_PURPLE('5', 0xAA00AA), GOLD('6', 0xFFAA00), GRAY('7', 0xAAAAAA),
    DARK_GRAY('8', 0x555555), BLUE('9', 0x5555FF), GREEN('a', 0x55FF55), AQUA('b', 0x55FFFF),
    RED('c', 0xFF5555), LIGHT_PURPLE('d', 0xFF55FF), YELLOW('e', 0xFFFF55), WHITE('f', 0xFFFFFF);

    private final char code;
    private final int rgb;

    McColor(char code, int rgb) {
        this.code = code;
        this.rgb = rgb;
    }

    public char code() {
        return code;
    }

    /** The color as {@code 0xRRGGBB}, exactly what the vanilla client draws it with. */
    public int rgb() {
        return rgb;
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
