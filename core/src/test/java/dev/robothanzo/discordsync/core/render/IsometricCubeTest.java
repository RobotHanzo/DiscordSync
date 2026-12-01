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
        assertThat(canvas.pixel(16, 40)).as("left side, 80 %").isEqualTo(0xFF00CC00);
        assertThat(canvas.pixel(48, 40)).as("right side, 60 %").isEqualTo(0xFF000099);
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

        // The hexagon covers 3/4 of its bounding square; allow a little for the antialiased edge.
        assertThat(opaque).isBetween((int) (64 * 64 * 0.72), (int) (64 * 64 * 0.82));
    }

    @Test
    void transparentTexelsStayTransparent() {
        Canvas canvas = new Canvas(64, 64);
        Texture clear = solid(0x00000000);

        IsometricCube.draw(canvas, 64, clear, clear, clear, 1.0);

        assertThat(canvas.pixel(32, 16)).isZero();
    }
}
