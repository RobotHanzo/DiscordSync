package dev.robothanzo.discordsync.core.render;

import dev.robothanzo.discordsync.core.text.McColor;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws an item tooltip the way Minecraft's classic GUI does ({@code GuiScreen.drawHoveringText}): a near-opaque dark
 * box with a purple gradient frame, the title on the first line, then a two pixel gap and one line every ten pixels.
 *
 * <p>Lines are strings with {@code §} formatting codes. Only {@code §} counts as a code here (not {@code &}), because
 * an item's lore is free text that may legitimately contain ampersands.
 */
public final class TooltipPainter {

    private static final int BACKGROUND = 0xF0100010;
    private static final int BORDER_TOP = 0x505000FF;
    private static final int BORDER_BOTTOM = 0x5028007F;
    /** Lines longer than this (in unscaled pixels) are cut off with "...". */
    private static final int MAX_LINE_WIDTH = 300;

    private final MinecraftFont font;

    public TooltipPainter(MinecraftFont font) {
        this.font = font;
    }

    /** One stretch of text in one style. */
    static final class Run {
        String text;
        final int rgb;
        final boolean bold;
        final boolean italic;
        final boolean underline;
        final boolean strike;

        Run(String text, int rgb, boolean bold, boolean italic, boolean underline, boolean strike) {
            this.text = text;
            this.rgb = rgb;
            this.bold = bold;
            this.italic = italic;
            this.underline = underline;
            this.strike = strike;
        }
    }

    /**
     * @param scale canvas pixels per game pixel
     * @return the tooltip including its frame
     */
    public Canvas paint(List<String> lines, int scale) {
        List<List<Run>> parsed = new ArrayList<List<Run>>();
        int textWidth = 0;
        for (String line : lines) {
            List<Run> runs = limit(parse(line));
            parsed.add(runs);
            textWidth = Math.max(textWidth, width(runs));
        }
        int textHeight = 8;
        if (parsed.size() > 1) {
            textHeight += 2 + (parsed.size() - 1) * 10;
        }

        // The frame reaches 4 pixels beyond the text on every side.
        Canvas canvas = new Canvas((textWidth + 8) * scale, (textHeight + 8) * scale);
        int x = 4;
        int y = 4;
        rect(canvas, scale, x - 3, y - 4, textWidth + 6, 1, BACKGROUND);
        rect(canvas, scale, x - 3, y + textHeight + 3, textWidth + 6, 1, BACKGROUND);
        rect(canvas, scale, x - 3, y - 3, textWidth + 6, textHeight + 6, BACKGROUND);
        rect(canvas, scale, x - 4, y - 3, 1, textHeight + 6, BACKGROUND);
        rect(canvas, scale, x + textWidth + 3, y - 3, 1, textHeight + 6, BACKGROUND);
        gradient(canvas, scale, x - 3, y - 2, 1, textHeight + 4);
        gradient(canvas, scale, x + textWidth + 2, y - 2, 1, textHeight + 4);
        rect(canvas, scale, x - 3, y - 3, textWidth + 6, 1, BORDER_TOP);
        rect(canvas, scale, x - 3, y + textHeight + 2, textWidth + 6, 1, BORDER_BOTTOM);

        for (int i = 0; i < parsed.size(); i++) {
            int lineY = y + (i == 0 ? 0 : 2 + 10 * i);
            draw(canvas, parsed.get(i), x, lineY, scale, true);  // shadows first, so they never cover other text
            draw(canvas, parsed.get(i), x, lineY, scale, false);
        }
        return canvas;
    }

    // ------------------------------------------------------------------ drawing

    private static void rect(Canvas canvas, int scale, int x, int y, int w, int h, int argb) {
        canvas.fillRect(x * scale, y * scale, w * scale, h * scale, argb);
    }

    private static void gradient(Canvas canvas, int scale, int x, int y, int w, int h) {
        canvas.fillVerticalGradient(x * scale, y * scale, w * scale, h * scale, BORDER_TOP, BORDER_BOTTOM);
    }

    private void draw(Canvas canvas, List<Run> runs, int x, int y, int scale, boolean shadow) {
        int cursor = x;
        int offset = shadow ? 1 : 0;
        for (Run run : runs) {
            int rgb = shadow ? (run.rgb & 0xFCFCFC) >> 2 : run.rgb;
            int start = cursor;
            for (int i = 0; i < run.text.length(); i++) {
                cursor += font.drawChar(canvas, run.text.charAt(i), (cursor + offset) * scale, (y + offset) * scale,
                    scale, rgb, run.bold, run.italic);
            }
            int color = 0xFF000000 | rgb;
            if (run.strike) {
                canvas.fillRect((start + offset) * scale, (y + 4 + offset) * scale, (cursor - start) * scale, scale, color);
            }
            if (run.underline) {
                canvas.fillRect((start + offset) * scale, (y + 8 + offset) * scale, (cursor - start) * scale, scale, color);
            }
        }
    }

    // ------------------------------------------------------------------ text

    private int width(List<Run> runs) {
        int width = 0;
        for (Run run : runs) {
            width += font.stringWidth(run.text, run.bold);
        }
        return width;
    }

    /** Cuts a line that is too wide and ends it with "...". */
    private List<Run> limit(List<Run> runs) {
        if (width(runs) <= MAX_LINE_WIDTH) {
            return runs;
        }
        int ellipsis = font.stringWidth("...", false);
        while (!runs.isEmpty() && width(runs) + ellipsis > MAX_LINE_WIDTH) {
            Run last = runs.get(runs.size() - 1);
            if (last.text.length() <= 1) {
                runs.remove(runs.size() - 1);
            } else {
                last.text = last.text.substring(0, last.text.length() - 1);
            }
        }
        int rgb = runs.isEmpty() ? McColor.WHITE.rgb() : runs.get(runs.size() - 1).rgb;
        runs.add(new Run("...", rgb, false, false, false, false));
        return runs;
    }

    /** Splits a line with {@code §} codes into styled runs, with the same rules as the vanilla renderer. */
    static List<Run> parse(String line) {
        List<Run> runs = new ArrayList<Run>();
        int rgb = McColor.WHITE.rgb();
        boolean bold = false;
        boolean italic = false;
        boolean underline = false;
        boolean strike = false;
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c != '§' || i + 1 >= line.length()) {
                text.append(c);
                continue;
            }
            if (text.length() > 0) {
                runs.add(new Run(text.toString(), rgb, bold, italic, underline, strike));
                text.setLength(0);
            }
            char code = Character.toLowerCase(line.charAt(++i));
            McColor color = McColor.byCode(code);
            if (color != null) {
                rgb = color.rgb();
                bold = false;
                italic = false;
                underline = false;
                strike = false;
            } else if (code == 'l') {
                bold = true;
            } else if (code == 'o') {
                italic = true;
            } else if (code == 'n') {
                underline = true;
            } else if (code == 'm') {
                strike = true;
            } else if (code != 'k') { // 'r' and anything unknown reset; obfuscation (k) is not drawn
                rgb = McColor.WHITE.rgb();
                bold = false;
                italic = false;
                underline = false;
                strike = false;
            }
        }
        if (text.length() > 0) {
            runs.add(new Run(text.toString(), rgb, bold, italic, underline, strike));
        }
        return runs;
    }
}
