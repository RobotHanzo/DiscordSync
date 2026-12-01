package dev.robothanzo.discordsync.core.render;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * The bitmap font of Minecraft's classic (pre-1.13) text renderer, rebuilt from the game's own font textures: the
 * 128x128 ASCII sheet, plus the 256 unicode pages with their {@code glyph_sizes.bin} for everything else (accents,
 * Greek, Chinese, ...). Widths and spacing follow {@code FontRenderer} so lines come out as wide as in the game.
 */
public final class MinecraftFont {

    private static final int PAGE_CACHE = 12;

    private final Texture ascii;
    private final int[] asciiWidth = new int[256];
    private final byte[] glyphSizes;
    private final TextureLibrary pages;
    private final Map<Integer, Optional<Texture>> pageCache =
        new LinkedHashMap<Integer, Optional<Texture>>(16, 0.75f, true);

    private MinecraftFont(Texture ascii, byte[] glyphSizes, TextureLibrary pages) {
        this.ascii = ascii;
        this.glyphSizes = glyphSizes;
        this.pages = pages;
        if (ascii != null) {
            measureAscii();
        }
    }

    /** Builds the font from the pack. Needs {@code font/ascii.png}; the unicode pages are optional. */
    static MinecraftFont load(TextureLibrary library) throws IOException {
        Optional<Texture> ascii = library.texture("minecraft:font/ascii");
        if (!ascii.isPresent()) {
            throw new IOException("the resource pack has no font/ascii.png, so text cannot be drawn");
        }
        Optional<byte[]> sizes = library.file("assets/minecraft/font/glyph_sizes.bin");
        byte[] glyphSizes = sizes.isPresent() && sizes.get().length >= 65536 ? sizes.get() : null;
        return new MinecraftFont(ascii.get(), glyphSizes, library);
    }

    /** For tests: a font made of the given textures. */
    static MinecraftFont of(Texture ascii, byte[] glyphSizes, TextureLibrary pages) {
        return new MinecraftFont(ascii, glyphSizes, pages);
    }

    /** Width of every glyph = its rightmost lit column + 2, exactly as {@code FontRenderer.readFontTexture} does. */
    private void measureAscii() {
        int cell = ascii.width() / 16;
        for (int c = 0; c < 256; c++) {
            int cellX = c % 16 * cell;
            int cellY = c / 16 * cell;
            int last = cell - 1;
            for (; last >= 0; last--) {
                boolean lit = false;
                for (int row = 0; row < cell && !lit; row++) {
                    lit = (ascii.pixel(cellX + last, cellY + row) >>> 24) > 0;
                }
                if (lit) {
                    break;
                }
            }
            if (c == ' ') {
                last = 2; // a space is four pixels wide
            }
            // For the usual 8 pixel cell this is simply last + 2; larger (HD) fonts scale down to 8 pixels.
            double factor = 8.0 / cell;
            asciiWidth[c] = (int) (0.5 + (last + 1) * factor) + 1;
        }
    }

    /** The advance of one character in unscaled pixels, not counting bold. */
    public int charWidth(char c) {
        if (c == ' ') {
            return 4;
        }
        if (c > ' ' && c < 127 && ascii != null) {
            return asciiWidth[c];
        }
        if (glyphSizes != null) {
            int size = glyphSizes[c] & 0xFF;
            if (size == 0) {
                return 0;
            }
            int start = size >>> 4;
            int end = size & 15;
            if (end > 7) {
                end = 15;
                start = 0;
            }
            return (end + 1 - start) / 2 + 1;
        }
        return c == '?' || ascii == null ? 0 : charWidth('?');
    }

    /** Width of a string without formatting codes, in unscaled pixels. */
    public int stringWidth(CharSequence text, boolean bold) {
        int width = 0;
        for (int i = 0; i < text.length(); i++) {
            width += charWidth(text.charAt(i)) + (bold ? 1 : 0);
        }
        return width;
    }

    /**
     * Draws one character with its top-left at pixel {@code (x, y)} of the canvas.
     *
     * @param scale  canvas pixels per font pixel
     * @param rgb    the color as {@code 0xRRGGBB}
     * @return the advance in unscaled font pixels
     */
    public int drawChar(Canvas canvas, char c, int x, int y, int scale, int rgb, boolean bold, boolean italic) {
        int advance = charWidth(c);
        if (c == ' ') {
            return advance + (bold ? 1 : 0);
        }
        boolean useAscii = c > ' ' && c < 127 && ascii != null;
        if (useAscii) {
            drawAscii(canvas, c, x, y, scale, rgb, italic);
            if (bold) {
                drawAscii(canvas, c, x + scale, y, scale, rgb, italic);
            }
        } else if (glyphSizes != null && advance > 0) {
            Texture page = page(c >> 8);
            if (page != null) {
                drawUnicode(canvas, page, c, x, y, scale, rgb, italic);
                if (bold) {
                    drawUnicode(canvas, page, c, x + Math.max(1, scale / 2), y, scale, rgb, italic);
                }
            }
        } else if (glyphSizes == null && ascii != null) {
            drawAscii(canvas, '?', x, y, scale, rgb, italic); // no unicode pages: show a question mark
        }
        return advance + (bold ? 1 : 0);
    }

    /**
     * How far an italic glyph is pushed sideways, in font pixels, at {@code t} font pixels below its top. Vanilla
     * does not shift whole rows: it tilts the glyph's quad from +1 at the top to -1 at the bottom and lets the GPU
     * sample the texture through that slant, so the edge steps once every few screen pixels. The glyphs are drawn the
     * same way here, pixel by pixel in canvas space, which is what keeps the slant smooth instead of jagged.
     */
    private static double lean(double t) {
        return 1.0 - t / 4.0;
    }

    private void drawAscii(Canvas canvas, char c, int x, int y, int scale, int rgb, boolean italic) {
        int cell = ascii.width() / 16;
        int cellX = c % 16 * cell;
        int cellY = c / 16 * cell;
        int padding = italic ? scale : 0; // the slant reaches one font pixel past the glyph on either side
        for (int dy = 0; dy < 8 * scale; dy++) {
            double t = (dy + 0.5) / scale;
            double shift = italic ? lean(t) : 0.0;
            int row = (int) (t * cell / 8);
            for (int dx = -padding; dx < 8 * scale + padding; dx++) {
                double u = (dx + 0.5) / scale - shift;
                if (u < 0 || u >= 8) {
                    continue;
                }
                paintTexel(canvas, ascii.pixel(cellX + (int) (u * cell / 8), cellY + row), x + dx, y + dy, rgb);
            }
        }
    }

    private void drawUnicode(Canvas canvas, Texture page, char c, int x, int y, int scale, int rgb, boolean italic) {
        int size = glyphSizes[c] & 0xFF;
        int start = size >>> 4;
        int end = size & 15;
        if (end > 7) {
            end = 15;
            start = 0;
        }
        int cell = page.width() / 16;
        int cellX = (c & 15) * cell;
        int cellY = ((c & 255) >> 4) * cell;
        double width = (end + 1 - start) / 2.0; // in a 16 pixel cell, drawn at half size
        int destWidth = (int) Math.ceil(width * scale);
        int padding = italic ? scale : 0;
        for (int dy = 0; dy < 8 * scale; dy++) {
            double t = (dy + 0.5) / scale;
            double shift = italic ? lean(t) : 0.0;
            int sy = (int) (t * cell / 8);
            for (int dx = -padding; dx < destWidth + padding; dx++) {
                double u = (dx + 0.5) / scale - shift;
                if (u < 0 || u >= width) {
                    continue;
                }
                int sx = (int) ((start + u * 2) * cell / 16.0);
                paintTexel(canvas, page.pixel(cellX + sx, cellY + sy), x + dx, y + dy, rgb);
            }
        }
    }

    /** Draws one pixel in {@code rgb} whose opacity is the texel's alpha (glyph textures are white on clear). */
    private static void paintTexel(Canvas canvas, int texel, int x, int y, int rgb) {
        int alpha = texel >>> 24;
        if (alpha != 0) {
            canvas.blend(x, y, alpha << 24 | rgb & 0xFFFFFF);
        }
    }

    private synchronized Texture page(int page) {
        Optional<Texture> cached = pageCache.get(page);
        if (cached == null) {
            cached = pages.loadUncached(String.format("minecraft:font/unicode_page_%02x", page));
            pageCache.put(page, cached);
            if (pageCache.size() > PAGE_CACHE) {
                Integer oldest = pageCache.keySet().iterator().next();
                pageCache.remove(oldest);
            }
        }
        return cached.orElse(null);
    }
}
