package dev.robothanzo.discordsync.core.render;

import dev.robothanzo.discordsync.core.testsupport.MemoryAssets;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MinecraftFontTest {

    private static final int WHITE = 0xFFFFFFFF;

    /** ASCII glyphs are 5x7 blocks, so 6 wide; an 'é' (233) has a unicode glyph 8 source pixels wide, so 5 wide. */
    private static MinecraftFont font(boolean withUnicode) {
        MemoryAssets assets = new MemoryAssets().font();
        if (withUnicode) {
            int[] page = new int[256 * 256];
            int cellX = (233 & 15) * 16;
            int cellY = ((233 & 255) >> 4) * 16;
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    page[(cellY + y) * 256 + cellX + x] = WHITE;
                }
            }
            assets.pixels("minecraft:font/unicode_page_00", 256, 256, page);
            byte[] sizes = new byte[65536];
            sizes[233] = 0x07; // starts at 0, ends at 7
            assets.add("assets/minecraft/font/glyph_sizes.bin", sizes);
        }
        TextureLibrary library = new TextureLibrary(assets);
        try {
            return library.font();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void asciiWidthIsTheRightmostLitColumnPlusTwo() {
        MinecraftFont font = font(false);

        assertThat(font.charWidth('A')).isEqualTo(6);
        assertThat(font.charWidth(' ')).isEqualTo(4);
        assertThat(font.stringWidth("AB C", false)).isEqualTo(6 + 6 + 4 + 6);
    }

    @Test
    void boldMakesEveryCharacterOnePixelWider() {
        MinecraftFont font = font(false);

        assertThat(font.stringWidth("AB", true)).isEqualTo(font.stringWidth("AB", false) + 2);
    }

    @Test
    void unicodeWidthFollowsGlyphSizes() {
        MinecraftFont font = font(true);

        assertThat(font.charWidth('é')).isEqualTo((7 + 1 - 0) / 2 + 1);
        assertThat(font.charWidth('ü')).as("no glyph recorded").isZero();
    }

    @Test
    void drawingPaintsTheGlyphInTheRequestedColor() {
        Canvas canvas = new Canvas(20, 20);

        int advance = font(false).drawChar(canvas, 'A', 2, 3, 1, 0xFF0000, false, false);

        assertThat(advance).isEqualTo(6);
        assertThat(canvas.pixel(2, 3)).isEqualTo(0xFFFF0000);
        assertThat(canvas.pixel(6, 9)).isEqualTo(0xFFFF0000);
        assertThat(canvas.pixel(7, 3)).as("beyond the glyph").isZero();
        assertThat(canvas.pixel(2, 10)).as("below the glyph").isZero();
    }

    @Test
    void scalingMakesEachFontPixelABlock() {
        Canvas canvas = new Canvas(40, 40);

        font(false).drawChar(canvas, 'A', 0, 0, 3, 0x00FF00, false, false);

        assertThat(canvas.pixel(0, 0)).isEqualTo(0xFF00FF00);
        assertThat(canvas.pixel(14, 20)).isEqualTo(0xFF00FF00); // last lit font pixel (4,6) -> 12..14, 18..20
        assertThat(canvas.pixel(15, 0)).isZero();
        assertThat(canvas.pixel(0, 21)).isZero();
    }

    @Test
    void boldDrawsTheGlyphTwiceOnePixelApart() {
        Canvas canvas = new Canvas(20, 20);

        int advance = font(false).drawChar(canvas, 'A', 0, 0, 1, 0xFFFFFF, true, false);

        assertThat(advance).isEqualTo(7);
        assertThat(canvas.pixel(5, 0)).as("the shifted copy").isEqualTo(WHITE);
    }

    @Test
    void italicLeansTheTopRightAndTheBottomLeft() {
        Canvas plain = new Canvas(20, 20);
        Canvas italic = new Canvas(20, 20);

        font(false).drawChar(plain, 'A', 4, 0, 1, 0xFFFFFF, false, false);
        font(false).drawChar(italic, 'A', 4, 0, 1, 0xFFFFFF, false, true);

        assertThat(plain.pixel(9, 0)).isZero();
        assertThat(italic.pixel(9, 0)).as("the top row shifts right").isNotZero();
        assertThat(plain.pixel(3, 6)).isZero();
        assertThat(italic.pixel(3, 6)).as("the bottom rows shift left").isNotZero();
    }

    @Test
    void italicIsASmoothSlantNotWholeFontPixelSteps() {
        int scale = 4;
        Canvas canvas = new Canvas(60, 40);

        font(false).drawChar(canvas, 'A', 16, 4, scale, 0xFFFFFF, false, true);

        int previousLeft = Integer.MIN_VALUE;
        int firstLeft = 0;
        int lastLeft = 0;
        for (int y = 4; y < 4 + 7 * scale; y++) {
            int left = -1;
            for (int x = 0; x < canvas.width() && left < 0; x++) {
                if (canvas.pixel(x, y) != 0) {
                    left = x;
                }
            }
            assertThat(left).as("row %d has pixels", y).isNotNegative();
            if (previousLeft != Integer.MIN_VALUE) {
                assertThat(previousLeft - left).as("the edge moves by at most one pixel per row (row %d)", y)
                    .isBetween(0, 1);
            } else {
                firstLeft = left;
            }
            previousLeft = left;
            lastLeft = left;
        }
        // vanilla leans a glyph by two font pixels over its 8 pixel height; seven of those rows are covered here
        assertThat(firstLeft - lastLeft).isBetween(6, 8);
    }

    @Test
    void aSpaceAdvancesWithoutDrawing() {
        Canvas canvas = new Canvas(10, 10);

        assertThat(font(false).drawChar(canvas, ' ', 0, 0, 1, 0xFFFFFF, false, false)).isEqualTo(4);
        assertThat(canvas.pixel(1, 1)).isZero();
    }

    @Test
    void unicodeGlyphsAreDrawnAtHalfSize() {
        Canvas canvas = new Canvas(30, 30);

        int advance = font(true).drawChar(canvas, 'é', 0, 0, 2, 0xFFFFFF, false, false);

        assertThat(advance).isEqualTo(5);
        assertThat(canvas.pixel(0, 0)).isEqualTo(WHITE);
        assertThat(canvas.pixel(7, 15)).as("8 source pixels at scale 2 = 8 wide, 8 font pixels tall = 16").isEqualTo(WHITE);
        assertThat(canvas.pixel(8, 0)).isZero();
    }

    @Test
    void withoutUnicodePagesAnUnknownCharacterShowsAQuestionMark() {
        Canvas canvas = new Canvas(20, 20);

        int advance = font(false).drawChar(canvas, 'é', 0, 0, 1, 0xFFFFFF, false, false);

        assertThat(advance).isEqualTo(6);
        assertThat(canvas.pixel(0, 0)).isEqualTo(WHITE);
    }
}
