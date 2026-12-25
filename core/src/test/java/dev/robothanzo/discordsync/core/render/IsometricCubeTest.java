package dev.robothanzo.discordsync.core.render;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class IsometricCubeTest {

    private static Texture solid(int argb) {
        int[] pixels = new int[16 * 16];
        Arrays.fill(pixels, argb);
        return new Texture(16, 16, pixels);
    }

    private static Canvas cube(double height) {
        Canvas canvas = new Canvas(64, 64);
        IsometricCube.draw(canvas, 64, solid(0xFFFF0000), solid(0xFF00FF00), solid(0xFF0000FF), height);
        return canvas;
    }

    @Test
    void theTopAndBothSidesShowTheirOwnTexturesWithVanillasLighting() {
        Canvas canvas = cube(1.0);

        assertThat(canvas.pixel(32, 16)).as("top, fully lit").isEqualTo(0xFFFF0000);
        assertThat(canvas.pixel(16, 40)).as("left side, 63.7 %").isEqualTo(0xFF00A200);
        assertThat(canvas.pixel(48, 40)).as("right side, 43.5 %").isEqualTo(0xFF00006F);
    }

    @Test
    void theCornersOutsideTheHexagonAreTransparent() {
        Canvas canvas = cube(1.0);

        assertThat(canvas.pixel(0, 0)).isZero();
        assertThat(canvas.pixel(63, 0)).isZero();
        assertThat(canvas.pixel(0, 63)).isZero();
        assertThat(canvas.pixel(63, 63)).isZero();
        assertThat(canvas.pixel(2, 2)).isZero();
    }

    @Test
    void aFullBlockReachesTheTopEdgeAndASlabSitsLower() {
        assertThat(cube(1.0).pixel(32, 2)).isNotZero();
        assertThat(cube(0.5).pixel(32, 2)).as("a half block starts a quarter of the way down").isZero();
        assertThat(cube(0.5).pixel(32, 20)).isNotZero();
    }

    @Test
    void aSlabKeepsItsBottomOnTheBottom() {
        assertThat(cube(0.5).pixel(16, 46)).isNotZero();
        assertThat(cube(0.5).pixel(32, 62)).isNotZero();
    }

    @Test
    void theSilhouetteIsAnEvenlyFilledHexagon() {
        Canvas canvas = cube(1.0);
        int opaque = 0;
        for (int y = 0; y < 64; y++) {
            for (int x = 0; x < 64; x++) {
                if (canvas.pixel(x, y) >>> 24 > 0) {
                    opaque++;
                }
            }
        }

        // The game's cube is 14.14 by 15.73 pixels of its 16 pixel slot, and the hexagon covers 3/4 of that box: 67 % of
        // the slot. Allow for the antialiased edge, which counts every partly covered pixel.
        assertThat(opaque).isBetween((int) (64 * 64 * 0.64), (int) (64 * 64 * 0.72));
    }

    @Test
    void theCubeHasTheProportionsTheGameDrawsIt() {
        Canvas canvas = cube(1.0);
        int left = 64;
        int right = -1;
        int top = 64;
        int bottom = -1;
        for (int y = 0; y < 64; y++) {
            for (int x = 0; x < 64; x++) {
                if (canvas.pixel(x, y) >>> 24 > 0) {
                    left = Math.min(left, x);
                    right = Math.max(right, x);
                    top = Math.min(top, y);
                    bottom = Math.max(bottom, y);
                }
            }
        }
        double width = (right - left + 1) / 4.0; // in pixels of a 16 pixel slot
        double height = (bottom - top + 1) / 4.0;

        assertThat(width).as("a cube is 10 * sqrt(2) pixels across").isBetween(13.9, 14.7);
        assertThat(height).as("and 10 * (sqrt(2) / 2 + cos 30) tall, so taller than wide").isBetween(15.5, 16.1);
        assertThat((left + right + 1) / 8.0).as("centred in the slot").isBetween(7.9, 8.1);
        // The corners of the top face sit a quarter of the way down; the vertical edges are 8.66 pixels long.
        assertThat(canvas.pixel(left + 1, 20)).as("left corner of the top face (3.67 pixels down)").isNotZero();
        assertThat(canvas.pixel(left + 1, 8)).as("above the left corner").isZero();
        assertThat(canvas.pixel(left + 1, 12 * 4 + 1)).as("left edge ends 12.33 pixels down").isNotZero();
        assertThat(canvas.pixel(left + 1, 13 * 4)).as("below the left edge").isZero();
    }

    @Test
    void transparentTexelsStayTransparent() {
        Canvas canvas = new Canvas(64, 64);
        Texture clear = solid(0x00000000);

        IsometricCube.draw(canvas, 64, clear, clear, clear, 1.0);

        assertThat(canvas.pixel(32, 16)).isZero();
    }
}
