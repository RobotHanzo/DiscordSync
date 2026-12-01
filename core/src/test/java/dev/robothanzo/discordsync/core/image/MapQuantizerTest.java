package dev.robothanzo.discordsync.core.image;

import dev.robothanzo.discordsync.core.config.ImageFit;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MapQuantizerTest {

    /** Base colors 1 (red), 2 (green), 3 (blue) and 4 (white); everything else does not exist. */
    private static MapPalette palette() {
        int[] base = new int[8];
        Arrays.fill(base, -1);
        base[1] = 0xFF0000;
        base[2] = 0x00FF00;
        base[3] = 0x0000FF;
        base[4] = 0xFFFFFF;
        return MapPalette.fromBaseColors(base);
    }

    private static ImageCodec.Pixels solid(int w, int h, int argb) {
        int[] pixels = new int[w * h];
        Arrays.fill(pixels, argb);
        return new ImageCodec.Pixels(w, h, pixels);
    }

    private static Set<Integer> distinct(byte[] map) {
        Set<Integer> out = new HashSet<Integer>();
        for (byte b : map) {
            out.add(b & 0xFF);
        }
        return out;
    }

    // ------------------------------------------------------------------ palette

    @Test
    void everyBaseColorGetsFourShadesWithTheVanillaBrightness() {
        MapPalette palette = palette();

        assertThat(palette.size()).isEqualTo(16);
        // red base id 1 -> byte values 4..7 with brightness 180, 220, 255, 135
        assertThat(palette.rgb(4)).isEqualTo(180 << 16);
        assertThat(palette.rgb(5)).isEqualTo(220 << 16);
        assertThat(palette.rgb(6)).isEqualTo(255 << 16);
        assertThat(palette.rgb(7)).isEqualTo(135 << 16);
    }

    @Test
    void transparentAndMissingColorsAreNotUsable() {
        MapPalette palette = palette();

        assertThat(palette.isUsable(0)).isFalse();
        assertThat(palette.isUsable(3)).isFalse();
        assertThat(palette.isUsable(36)).isFalse();
        assertThat(palette.rgb(0)).isEqualTo(-1);
    }

    @Test
    void nearestFindsTheClosestColorAndMapsAnExactColorToItself() {
        MapPalette palette = palette();

        assertThat(palette.nearest(255, 0, 0)).isEqualTo(6);       // pure red = brightest red shade
        assertThat(palette.nearest(250, 10, 10)).isEqualTo(6);
        assertThat(palette.nearest(0, 250, 5)).isEqualTo(10);      // green base id 2 -> 8..11, brightest is 10
        assertThat(palette.nearest(255, 255, 255)).isEqualTo(18);  // white base id 4 -> 16..19
    }

    @Test
    void anEmptyPaletteIsRejected() {
        int[] none = new int[4];
        Arrays.fill(none, -1);

        assertThatThrownBy(() -> MapPalette.fromBaseColors(none)).isInstanceOf(IllegalArgumentException.class);
    }

    // ------------------------------------------------------------------ quantizing

    @Test
    void aSolidImageBecomesOneColor() {
        byte[] map = MapQuantizer.quantize(solid(64, 64, 0xFFFF0000), palette(), ImageFit.STRETCH, false);

        assertThat(map).hasSize(128 * 128);
        assertThat(distinct(map)).containsExactly(6);
    }

    @Test
    void fitKeepsTheAspectRatioAndLeavesTheRestTransparent() {
        // 2:1 image -> 128 wide, 64 tall, centred: rows 32..95 painted, the bars above and below blank.
        byte[] map = MapQuantizer.quantize(solid(200, 100, 0xFFFF0000), palette(), ImageFit.FIT, false);

        assertThat(map[0]).isZero();
        assertThat(map[31 * 128 + 64]).isZero();
        assertThat(map[32 * 128 + 64]).isEqualTo((byte) 6);
        assertThat(map[95 * 128 + 64]).isEqualTo((byte) 6);
        assertThat(map[96 * 128 + 64]).isZero();
        assertThat(map[127 * 128 + 127]).isZero();
    }

    @Test
    void fitOnATallImageLeavesBarsOnTheSides() {
        byte[] map = MapQuantizer.quantize(solid(50, 100, 0xFF00FF00), palette(), ImageFit.FIT, false);

        assertThat(map[64 * 128 + 10]).isZero();
        assertThat(map[64 * 128 + 64]).isEqualTo((byte) 10);
        assertThat(map[64 * 128 + 120]).isZero();
    }

    @Test
    void fillCropsTheMiddleAndCoversTheWholeMap() {
        // Left third red, middle green, right third blue; FILL on a wide image keeps the square middle.
        int w = 300;
        int h = 100;
        int[] pixels = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                pixels[y * w + x] = x < 100 ? 0xFFFF0000 : (x < 200 ? 0xFF00FF00 : 0xFF0000FF);
            }
        }

        byte[] map = MapQuantizer.quantize(new ImageCodec.Pixels(w, h, pixels), palette(), ImageFit.FILL, false);

        assertThat(distinct(map)).containsExactly(10);
    }

    @Test
    void stretchFillsTheMapWhateverTheShape() {
        byte[] map = MapQuantizer.quantize(solid(500, 20, 0xFF0000FF), palette(), ImageFit.STRETCH, false);

        assertThat(map[0]).isEqualTo((byte) 14);
        assertThat(map[127 * 128 + 127]).isEqualTo((byte) 14);
    }

    @Test
    void transparentPixelsStayTransparent() {
        int[] pixels = new int[4];
        pixels[0] = 0xFFFF0000;
        pixels[1] = 0x00FF0000;
        pixels[2] = 0x40FF0000; // mostly see-through
        pixels[3] = 0xFFFF0000;

        byte[] map = MapQuantizer.quantize(new ImageCodec.Pixels(2, 2, pixels), palette(), ImageFit.STRETCH, false);

        assertThat(map[0]).isEqualTo((byte) 6);
        assertThat(map[127]).isZero();
        assertThat(map[127 * 128]).isZero();
        assertThat(map[127 * 128 + 127]).isEqualTo((byte) 6);
    }

    @Test
    void shrinkingAveragesInsteadOfSkippingPixels() {
        // Alternating black and white pixels average to gray: the result must not be pure white or pure black.
        int w = 256;
        int[] pixels = new int[w * w];
        for (int y = 0; y < w; y++) {
            for (int x = 0; x < w; x++) {
                pixels[y * w + x] = (x + y) % 2 == 0 ? 0xFF000000 : 0xFFFFFFFF;
            }
        }
        int[] gray = new int[8];
        Arrays.fill(gray, -1);
        gray[1] = 0x000000;
        gray[2] = 0x808080;
        gray[3] = 0xFFFFFF;

        byte[] map = MapQuantizer.quantize(new ImageCodec.Pixels(w, w, pixels), MapPalette.fromBaseColors(gray),
            ImageFit.STRETCH, false);

        int shown = MapPalette.fromBaseColors(gray).rgb(map[64 * 128 + 64] & 0xFF);
        int channel = shown & 0xFF;
        assertThat(channel).isBetween(90, 190);
    }

    @Test
    void enlargingKeepsPixelArtCrisp() {
        // 2x2 image -> 128x128: each source pixel becomes a 64x64 block of exactly one color.
        int[] pixels = {0xFFFF0000, 0xFF00FF00, 0xFF0000FF, 0xFFFFFFFF};

        byte[] map = MapQuantizer.quantize(new ImageCodec.Pixels(2, 2, pixels), palette(), ImageFit.STRETCH, false);

        assertThat(map[10 * 128 + 10]).isEqualTo((byte) 6);
        assertThat(map[10 * 128 + 100]).isEqualTo((byte) 10);
        assertThat(map[100 * 128 + 10]).isEqualTo((byte) 14);
        assertThat(map[100 * 128 + 100]).isEqualTo((byte) 18);
        assertThat(map[63 * 128 + 63]).isEqualTo((byte) 6);
        assertThat(map[63 * 128 + 64]).isEqualTo((byte) 10);
    }

    @Test
    void ditheringUsesMoreThanOneColorToImitateAColorTheMapLacks() {
        // A flat mid-gray between black and white cannot be shown directly; dithering mixes the two.
        int[] gray = new int[8];
        Arrays.fill(gray, -1);
        gray[1] = 0x000000;
        gray[3] = 0xFFFFFF;
        MapPalette palette = MapPalette.fromBaseColors(gray);
        ImageCodec.Pixels image = solid(128, 128, 0xFF9A9A9A);

        Set<Integer> plain = distinct(MapQuantizer.quantize(image, palette, ImageFit.STRETCH, false));
        Set<Integer> dithered = distinct(MapQuantizer.quantize(image, palette, ImageFit.STRETCH, true));

        assertThat(plain).hasSize(1);
        assertThat(dithered.size()).isGreaterThan(1);
    }

    @Test
    void quantizingIsDeterministic() {
        int[] pixels = new int[100 * 100];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = 0xFF000000 | (i * 7919) & 0xFFFFFF;
        }
        ImageCodec.Pixels image = new ImageCodec.Pixels(100, 100, pixels);

        assertThat(MapQuantizer.quantize(image, palette(), ImageFit.FIT, true))
            .isEqualTo(MapQuantizer.quantize(image, palette(), ImageFit.FIT, true));
    }

    @Test
    void aOnePixelImageDoesNotCrash() {
        byte[] map = MapQuantizer.quantize(solid(1, 1, 0xFFFF0000), palette(), ImageFit.FIT, true);

        assertThat(map).hasSize(128 * 128);
        assertThat(map[64 * 128 + 64]).isEqualTo((byte) 6);
    }

    @Test
    void anExtremelyThinImageStillGetsAtLeastOneRow() {
        byte[] map = MapQuantizer.quantize(solid(4000, 1, 0xFFFF0000), palette(), ImageFit.FIT, false);

        assertThat(distinct(map)).contains(6);
    }
}
