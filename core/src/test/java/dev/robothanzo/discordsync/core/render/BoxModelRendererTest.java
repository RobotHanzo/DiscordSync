package dev.robothanzo.discordsync.core.render;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BoxModelRendererTest {

    private static final int SIZE = 64;
    private static final int RED = 0xFFFF0000;
    private static final int GREEN = 0xFF00FF00;
    private static final int BLUE = 0xFF0000FF;
    private static final int YELLOW = 0xFFFFFF00;
    private static final int[] FACES = {BoxModelRenderer.DOWN, BoxModelRenderer.UP, BoxModelRenderer.NORTH,
        BoxModelRenderer.SOUTH, BoxModelRenderer.WEST, BoxModelRenderer.EAST};

    // ------------------------------------------------------------------ helpers

    private static Texture solid(int argb) {
        int[] pixels = new int[16 * 16];
        Arrays.fill(pixels, argb);
        return new Texture(16, 16, pixels);
    }

    /** Every texel a different color, so a wrong orientation or crop cannot go unnoticed. */
    private static Texture pattern(int seed) {
        int[] pixels = new int[16 * 16];
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                pixels[y * 16 + x] = 0xFF000000 | (x * 16 & 0xFF) << 16 | (y * 16 & 0xFF) << 8 | (seed * 40 & 0xFF);
            }
        }
        return new Texture(16, 16, pixels);
    }

    /** Top left red, top right green, bottom left blue, bottom right yellow. */
    private static Texture quadrants() {
        int[] pixels = new int[16 * 16];
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                pixels[y * 16 + x] = y < 8 ? (x < 8 ? RED : GREEN) : (x < 8 ? BLUE : YELLOW);
            }
        }
        return new Texture(16, 16, pixels);
    }

    private static BoxModelRenderer.Part box(double x0, double y0, double z0, double x1, double y1, double z1) {
        return new BoxModelRenderer.Part(x0, y0, z0, x1, y1, z1);
    }

    private static BoxModelRenderer.Part solidBox(double x0, double y0, double z0, double x1, double y1, double z1,
                                                  int argb) {
        Texture texture = solid(argb);
        BoxModelRenderer.Part part = box(x0, y0, z0, x1, y1, z1);
        for (int face : FACES) {
            part.texture(face, texture);
        }
        return part;
    }

    private static Canvas draw(BoxModelRenderer.Part... parts) {
        Canvas canvas = new Canvas(SIZE, SIZE);
        BoxModelRenderer.draw(canvas, SIZE, Arrays.asList(parts));
        return canvas;
    }

    private static Canvas draw(double scale, double tx, double ty, double tz, BoxModelRenderer.Part... parts) {
        Canvas canvas = new Canvas(SIZE, SIZE);
        BoxModelRenderer.draw(canvas, SIZE, Arrays.asList(parts), scale, tx, ty, tz);
        return canvas;
    }

    /** The pixel a point of block space lands on under the default model transform. */
    private static int at(Canvas canvas, double x, double y, double z) {
        return at(canvas, x, y, z, 1.0, -0.5, -0.5, -0.5);
    }

    private static int at(Canvas canvas, double x, double y, double z, double scale, double tx, double ty, double tz) {
        double[] screen = BoxModelRenderer.project(x, y, z, scale, tx, ty, tz);
        return canvas.pixel((int) Math.floor(screen[0] * SIZE), (int) Math.floor(screen[1] * SIZE));
    }

    /** left, top, right, bottom of the pixels that are not clear, in pixels of the canvas. */
    private static int[] bounds(Canvas canvas) {
        int left = Integer.MAX_VALUE;
        int top = Integer.MAX_VALUE;
        int right = -1;
        int bottom = -1;
        for (int y = 0; y < canvas.height(); y++) {
            for (int x = 0; x < canvas.width(); x++) {
                if (canvas.pixel(x, y) >>> 24 != 0) {
                    left = Math.min(left, x);
                    top = Math.min(top, y);
                    right = Math.max(right, x);
                    bottom = Math.max(bottom, y);
                }
            }
        }
        return new int[] {left, top, right, bottom};
    }

    private static int opaquePixels(Canvas canvas) {
        int count = 0;
        for (int y = 0; y < canvas.height(); y++) {
            for (int x = 0; x < canvas.width(); x++) {
                if (canvas.pixel(x, y) >>> 24 != 0) {
                    count++;
                }
            }
        }
        return count;
    }

    private static int differences(Canvas a, Canvas b) {
        int different = 0;
        for (int y = 0; y < a.height(); y++) {
            for (int x = 0; x < a.width(); x++) {
                if (a.pixel(x, y) != b.pixel(x, y)) {
                    different++;
                }
            }
        }
        return different;
    }

    // ------------------------------------------------------------------ the unit cube is the existing cube

    private void assertSameAsIsometricCube(double height, int size) {
        Texture top = pattern(1);
        Texture left = pattern(2);
        Texture right = pattern(3);
        Canvas expected = new Canvas(size, size);
        IsometricCube.draw(expected, size, top, left, right, height);

        Canvas actual = new Canvas(size, size);
        BoxModelRenderer.draw(actual, size, Collections.singletonList(box(0, 0, 0, 1, height, 1)
            .texture(BoxModelRenderer.UP, top).texture(BoxModelRenderer.SOUTH, left)
            .texture(BoxModelRenderer.EAST, right)));

        assertThat(opaquePixels(expected)).as("there is something to compare").isGreaterThan(size * size / 8);
        assertThat(differences(actual, expected)).as("pixels that differ for height " + height).isZero();
    }

    @Test
    void aFullUnitBoxIsDrawnPixelForPixelLikeTheIsometricCube() {
        assertSameAsIsometricCube(1.0, 64);
        assertSameAsIsometricCube(1.0, 16);
        assertSameAsIsometricCube(1.0, 48);
    }

    @Test
    void aHalfHeightBoxIsDrawnPixelForPixelLikeAHalfCube() {
        assertSameAsIsometricCube(0.5, 64);
        assertSameAsIsometricCube(0.5, 16);
    }

    @Test
    void aSixteenthHighBoxIsDrawnPixelForPixelLikeAThinSlab() {
        assertSameAsIsometricCube(0.0625, 64);
        assertSameAsIsometricCube(0.0625, 16);
    }

    @Test
    void theThreeVisibleFacesAreTheTopTheSouthOnTheLeftAndTheEastOnTheRight() {
        Canvas canvas = draw(box(0, 0, 0, 1, 1, 1).texture(BoxModelRenderer.UP, solid(RED))
            .texture(BoxModelRenderer.SOUTH, solid(GREEN)).texture(BoxModelRenderer.EAST, solid(BLUE)));

        assertThat(canvas.pixel(32, 16)).as("top, fully lit").isEqualTo(0xFFFF0000);
        assertThat(canvas.pixel(16, 40)).as("left side, 63.7 %").isEqualTo(0xFF00A200);
        assertThat(canvas.pixel(48, 40)).as("right side, 43.5 %").isEqualTo(0xFF00006F);
        assertThat(canvas.pixel(0, 0)).isZero();
    }

    @Test
    void thePointsOfTheCubeLandWhereTheGameDrawsThem() {
        double halfWidth = 10 * Math.sqrt(0.5) / 16;
        double halfDepth = halfWidth / 2;
        double edge = 10 * Math.sqrt(0.75) / 16;
        double[] northWestTop = BoxModelRenderer.project(0, 1, 0, 1, -0.5, -0.5, -0.5);
        double[] southEastTop = BoxModelRenderer.project(1, 1, 1, 1, -0.5, -0.5, -0.5);
        double[] southEastBottom = BoxModelRenderer.project(1, 0, 1, 1, -0.5, -0.5, -0.5);
        double[] southWestTop = BoxModelRenderer.project(0, 1, 1, 1, -0.5, -0.5, -0.5);
        double[] northEastTop = BoxModelRenderer.project(1, 1, 0, 1, -0.5, -0.5, -0.5);

        assertThat(northWestTop[0]).isCloseTo(0.5, org.assertj.core.data.Offset.offset(1e-9));
        assertThat(northWestTop[1]).as("the far corner of the top").isCloseTo(0.5 - halfDepth - edge / 2,
            org.assertj.core.data.Offset.offset(1e-9));
        assertThat(southEastTop[0]).isCloseTo(0.5, org.assertj.core.data.Offset.offset(1e-9));
        assertThat(southEastTop[1] - northWestTop[1]).isCloseTo(2 * halfDepth, org.assertj.core.data.Offset.offset(1e-9));
        assertThat(southEastBottom[1] - southEastTop[1]).as("a vertical edge").isCloseTo(edge,
            org.assertj.core.data.Offset.offset(1e-9));
        assertThat(southWestTop[0]).as("south is the left corner").isCloseTo(0.5 - halfWidth,
            org.assertj.core.data.Offset.offset(1e-9));
        assertThat(northEastTop[0]).as("east is the right corner").isCloseTo(0.5 + halfWidth,
            org.assertj.core.data.Offset.offset(1e-9));
    }

    // ------------------------------------------------------------------ texture orientation of every face

    /**
     * Looks at the corner regions of one face of a box with the four-quadrant texture. {@code corners} lists, per quadrant
     * (top left, top right, bottom left, bottom right as seen from outside the face), the block space point just
     * inside that corner of the face.
     */
    private void assertQuadrants(int face, double[][] corners, double light) {
        BoxModelRenderer.Part part = box(0, 0, 0, 1, 1, 1).texture(face, quadrants());
        Canvas canvas = draw(part);
        int[] expected = {RED, GREEN, BLUE, YELLOW};
        for (int i = 0; i < 4; i++) {
            double[] p = corners[i];
            assertThat(at(canvas, p[0], p[1], p[2])).as("face " + face + " quadrant " + i)
                .isEqualTo(Canvas.shade(expected[i], light));
        }
    }

    private static double[][] corners(double[] topLeft, double[] topRight, double[] bottomLeft, double[] bottomRight) {
        return new double[][] {topLeft, topRight, bottomLeft, bottomRight};
    }

    @Test
    void theSouthFaceRunsWestToEastAndTopToBottom() {
        assertQuadrants(BoxModelRenderer.SOUTH, corners(new double[] {0.1, 0.9, 1}, new double[] {0.9, 0.9, 1},
            new double[] {0.1, 0.1, 1}, new double[] {0.9, 0.1, 1}), IsometricCube.LEFT_LIGHT);
    }

    @Test
    void theEastFaceRunsSouthToNorthAndTopToBottom() {
        assertQuadrants(BoxModelRenderer.EAST, corners(new double[] {1, 0.9, 0.9}, new double[] {1, 0.9, 0.1},
            new double[] {1, 0.1, 0.9}, new double[] {1, 0.1, 0.1}), IsometricCube.RIGHT_LIGHT);
    }

    @Test
    void theTopRunsWestToEastAndNorthToSouth() {
        assertQuadrants(BoxModelRenderer.UP, corners(new double[] {0.1, 1, 0.1}, new double[] {0.9, 1, 0.1},
            new double[] {0.1, 1, 0.9}, new double[] {0.9, 1, 0.9}), 1.0);
    }

    @Test
    void theNorthFaceRunsEastToWestSeenFromInside() {
        // Seen from outside (from the north) east is on the left; this face is only visible from inside.
        assertQuadrants(BoxModelRenderer.NORTH, corners(new double[] {0.9, 0.9, 0}, new double[] {0.1, 0.9, 0},
            new double[] {0.9, 0.1, 0}, new double[] {0.1, 0.1, 0}), 0.7459);
    }

    @Test
    void theWestFaceRunsNorthToSouthSeenFromInside() {
        assertQuadrants(BoxModelRenderer.WEST, corners(new double[] {0, 0.9, 0.1}, new double[] {0, 0.9, 0.9},
            new double[] {0, 0.1, 0.1}, new double[] {0, 0.1, 0.9}), 0.7216);
    }

    @Test
    void theBottomRunsWestToEastAndNorthToSouthSeenFromInside() {
        assertQuadrants(BoxModelRenderer.DOWN, corners(new double[] {0.1, 0, 0.1}, new double[] {0.9, 0, 0.1},
            new double[] {0.1, 0, 0.9}, new double[] {0.9, 0, 0.9}), 0.4);
    }

    // ------------------------------------------------------------------ cropping of partial boxes

    @Test
    void aPartialBoxShowsTheCroppedPartOfTheTextureNotAStretchedOne() {
        // Left half of the texture red, right half blue.
        int[] halves = new int[16 * 16];
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                halves[y * 16 + x] = x < 8 ? RED : BLUE;
            }
        }
        Texture texture = new Texture(16, 16, halves);

        Canvas west = draw(box(0, 0, 0, 0.5, 1, 1).texture(BoxModelRenderer.UP, texture)
            .texture(BoxModelRenderer.SOUTH, texture));
        Canvas east = draw(box(0.5, 0, 0, 1, 1, 1).texture(BoxModelRenderer.UP, texture)
            .texture(BoxModelRenderer.SOUTH, texture));

        assertThat(at(west, 0.1, 1, 0.5)).as("top of the west half: the left half of the texture").isEqualTo(RED);
        assertThat(at(west, 0.4, 1, 0.5)).isEqualTo(RED);
        assertThat(at(east, 0.6, 1, 0.5)).as("top of the east half: the right half of the texture").isEqualTo(BLUE);
        assertThat(at(east, 0.9, 1, 0.5)).isEqualTo(BLUE);
        assertThat(at(west, 0.4, 0.5, 1)).isEqualTo(Canvas.shade(RED, IsometricCube.LEFT_LIGHT));
        assertThat(at(east, 0.6, 0.5, 1)).isEqualTo(Canvas.shade(BLUE, IsometricCube.LEFT_LIGHT));
    }

    @Test
    void aLowBoxShowsTheBottomOfASideTexture() {
        int[] halves = new int[16 * 16];
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                halves[y * 16 + x] = y < 8 ? RED : BLUE; // top half red, bottom half blue
            }
        }
        Texture texture = new Texture(16, 16, halves);

        Canvas canvas = draw(box(0, 0, 0, 1, 0.5, 1).texture(BoxModelRenderer.SOUTH, texture));

        assertThat(at(canvas, 0.5, 0.45, 1)).as("a half-high block shows the lower half of the texture")
            .isEqualTo(Canvas.shade(BLUE, IsometricCube.LEFT_LIGHT));
        assertThat(at(canvas, 0.5, 0.05, 1)).isEqualTo(Canvas.shade(BLUE, IsometricCube.LEFT_LIGHT));
    }

    @Test
    void aReplacementCropAndAFlipCanBeGivenPerFace() {
        Texture texture = quadrants();
        // The bottom right quarter of the texture over the whole top face.
        Canvas bottomRight = draw(box(0, 0, 0, 1, 1, 1).texture(BoxModelRenderer.UP, texture, 0.5, 0.5, 1, 1));
        // Mirrored: u0 > u1.
        Canvas mirrored = draw(box(0, 0, 0, 1, 1, 1).texture(BoxModelRenderer.UP, texture, 1, 0, 0, 1));

        assertThat(at(bottomRight, 0.1, 1, 0.1)).isEqualTo(YELLOW);
        assertThat(at(bottomRight, 0.9, 1, 0.9)).isEqualTo(YELLOW);
        assertThat(at(mirrored, 0.1, 1, 0.1)).as("north-west is now what was north-east").isEqualTo(GREEN);
        assertThat(at(mirrored, 0.9, 1, 0.1)).isEqualTo(RED);
    }

    // ------------------------------------------------------------------ thin boxes

    @Test
    void aBoxThinInZShowsABigFaceOnTheLeftAndThinStripsOnTheTopAndTheRight() {
        Canvas canvas = draw(box(0, 0, 0.875, 1, 1, 1).texture(BoxModelRenderer.UP, solid(RED))
            .texture(BoxModelRenderer.SOUTH, solid(GREEN)).texture(BoxModelRenderer.EAST, solid(BLUE)));

        assertThat(canvas.pixel(16, 40)).as("the big face is the left one").isEqualTo(0xFF00A200);
        assertThat(canvas.pixel(30, 40)).as("and spans the left half of the cube").isEqualTo(0xFF00A200);
        assertThat(canvas.pixel(48, 40)).as("nothing where the east face of a full block would be").isZero();
        assertThat(canvas.pixel(32, 16)).as("nothing where the top of a full block would be").isZero();
        // The strips run along the front edges: the top of the panel, and its end at the east.
        assertThat(at(canvas, 0.5, 1, 0.94)).as("thin top strip").isEqualTo(RED);
        assertThat(at(canvas, 1, 0.5, 0.94)).as("thin end strip on the right").isEqualTo(0xFF00006F);
        assertThat(at(canvas, 0.5, 1, 0.5)).as("above the panel's missing body").isZero();
        // The panel is a bit more than an eighth of the cube thick: the strip is narrower than the big face by far.
        int stripWidth = 0;
        for (int x = 0; x < SIZE; x++) {
            if (canvas.pixel(x, 30) == 0xFF00006F) {
                stripWidth++;
            }
        }
        assertThat(stripWidth).as("the end strip is thin (one eighth of a face)").isBetween(1, 6);
    }

    // ------------------------------------------------------------------ see-through

    @Test
    void aTransparentTexelLetsTheBoxBehindShowThrough() {
        // A panel in front (towards the south) with a transparent right half, and a coloured block behind it.
        int[] halfClear = new int[16 * 16];
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 8; x++) {
                halfClear[y * 16 + x] = RED;
            }
        }
        Texture panelTexture = new Texture(16, 16, halfClear);
        BoxModelRenderer.Part front = box(0, 0, 0.875, 1, 1, 1).texture(BoxModelRenderer.SOUTH, panelTexture);
        BoxModelRenderer.Part behind = box(0, 0, 0, 1, 1, 0.5).texture(BoxModelRenderer.SOUTH, solid(BLUE));

        Canvas canvas = draw(front, behind);

        // A viewer's ray runs one block east for every block it goes north, so the point (0.2, 0.3, 0.5) of the block
        // behind is seen through the panel at x = 0.7, the transparent half.
        assertThat(at(canvas, 0.2, 0.3, 0.5)).as("through the clear half the block behind shows")
            .isEqualTo(Canvas.shade(BLUE, IsometricCube.LEFT_LIGHT));
        assertThat(at(canvas, 0.2, 0.3, 1)).as("the opaque half hides it").isEqualTo(Canvas.shade(RED, IsometricCube.LEFT_LIGHT));
        assertThat(opaquePixels(draw(front))).as("without the block behind the clear half is empty").isGreaterThan(0);
        assertThat(at(draw(front), 0.7, 0.5, 1)).isZero();
    }

    @Test
    void theOrderOfTheBoxesDoesNotMatterOnlyTheirDepth() {
        BoxModelRenderer.Part near = solidBox(0, 0, 0.5, 1, 1, 1, RED);
        BoxModelRenderer.Part far = solidBox(0, 0, 0, 1, 1, 0.4, BLUE);

        assertThat(differences(draw(near, far), draw(far, near))).isZero();
        assertThat(at(draw(near, far), 0.5, 0.5, 1)).isEqualTo(Canvas.shade(RED, IsometricCube.LEFT_LIGHT));
    }

    @Test
    void aTextureWithoutTransparencyAtAllNeverShowsWhatIsBehindIt() {
        BoxModelRenderer.Part front = solidBox(0, 0, 0.5, 1, 1, 1, RED);
        BoxModelRenderer.Part behind = solidBox(0, 0, 0, 1, 1, 0.5, BLUE);

        Canvas canvas = draw(front, behind);

        assertThat(at(canvas, 0.5, 0.5, 1)).isEqualTo(Canvas.shade(RED, IsometricCube.LEFT_LIGHT));
        assertThat(at(canvas, 1, 0.5, 0.75)).isEqualTo(Canvas.shade(RED, IsometricCube.RIGHT_LIGHT));
        assertThat(at(canvas, 1, 0.5, 0.25)).isEqualTo(Canvas.shade(BLUE, IsometricCube.RIGHT_LIGHT));
    }

    /** A hollow square frame in the XY plane (thin in Z), made of four boxes around a hole. */
    private static BoxModelRenderer.Part[] hollowFrame(double thickness, double z0, double z1) {
        Texture frame = solid(YELLOW);
        return new BoxModelRenderer.Part[] {
            box(0, 0, z0, 1, thickness, z1).texture(BoxModelRenderer.UP, frame).texture(BoxModelRenderer.SOUTH, frame)
                .texture(BoxModelRenderer.EAST, frame), // bottom bar
            box(0, 1 - thickness, z0, 1, 1, z1).texture(BoxModelRenderer.UP, frame)
                .texture(BoxModelRenderer.SOUTH, frame).texture(BoxModelRenderer.EAST, frame), // top bar
            box(0, thickness, z0, thickness, 1 - thickness, z1).texture(BoxModelRenderer.UP, frame)
                .texture(BoxModelRenderer.SOUTH, frame).texture(BoxModelRenderer.EAST, frame), // west bar
            box(1 - thickness, thickness, z0, 1, 1 - thickness, z1).texture(BoxModelRenderer.UP, frame)
                .texture(BoxModelRenderer.SOUTH, frame).texture(BoxModelRenderer.EAST, frame)}; // east bar
    }

    @Test
    void aThinHollowFrameShowsTheBackgroundThroughItsHole() {
        Canvas canvas = draw(hollowFrame(0.25, 0.875, 1.0));

        assertThat(at(canvas, 0.1, 0.5, 1)).as("the west bar, seen from the south").isEqualTo(Canvas.shade(YELLOW, IsometricCube.LEFT_LIGHT));
        assertThat(at(canvas, 0.5, 0.1, 1)).as("the bottom bar").isEqualTo(Canvas.shade(YELLOW, IsometricCube.LEFT_LIGHT));
        assertThat(at(canvas, 0.5, 0.5, 1)).as("the middle of the hole is clear: nothing behind").isZero();
        Canvas solidPanel = draw(solidBox(0, 0, 0.875, 1, 1, 1, YELLOW));
        assertThat(opaquePixels(canvas)).as("the hole costs a good part of the pixels")
            .isLessThan(opaquePixels(solidPanel) * 9 / 10);
    }

    @Test
    void aThickHollowFrameShowsItsInnerFacesThroughTheHole() {
        Canvas canvas = draw(hollowFrame(0.25, 0.5, 1.0));

        // Looking through the hole from the viewer's side one sees the inner face of the west bar (it faces east) and the
        // top of the bottom bar (it faces up) rather than the background.
        assertThat(at(canvas, 0.25, 0.5, 0.75)).as("inner east-facing face of the west bar")
            .isEqualTo(Canvas.shade(YELLOW, IsometricCube.RIGHT_LIGHT));
        assertThat(at(canvas, 0.4, 0.25, 0.75)).as("inner top face of the bottom bar")
            .isEqualTo(Canvas.shade(YELLOW, 1.0));
        assertThat(at(canvas, 0.6, 0.6, 1)).as("a ray through the hole that leaves by the far side").isNotZero();
    }

    @Test
    void aFrameWithAGlassPaneInItShowsThePaneInTheHole() {
        BoxModelRenderer.Part[] frame = hollowFrame(0.25, 0.5, 1.0);
        List<BoxModelRenderer.Part> parts = new ArrayList<BoxModelRenderer.Part>(Arrays.asList(frame));
        parts.add(box(0.25, 0.25, 0.6, 0.75, 0.75, 0.7).texture(BoxModelRenderer.SOUTH, solid(BLUE)));

        Canvas canvas = new Canvas(SIZE, SIZE);
        BoxModelRenderer.draw(canvas, SIZE, parts);

        assertThat(at(canvas, 0.35, 0.4, 0.7)).as("the pane's south face is seen through the hole")
            .isEqualTo(Canvas.shade(BLUE, IsometricCube.LEFT_LIGHT));
    }

    @Test
    void aPartiallyTranslucentTextelBlendsOverWhatIsBehind() {
        Texture glass = solid(0x80FF0000);
        BoxModelRenderer.Part front = box(0, 0, 0.75, 1, 1, 1).texture(BoxModelRenderer.SOUTH, glass);
        BoxModelRenderer.Part behind = box(0, 0, 0, 1, 1, 0.5).texture(BoxModelRenderer.SOUTH, solid(BLUE));

        int color = at(draw(front, behind), 0.8, 0.7, 1);

        assertThat(color >>> 24).isEqualTo(255);
        assertThat(color >> 16 & 0xFF).as("red from the glass").isGreaterThan(80);
        assertThat(color & 0xFF).as("blue from behind it").isGreaterThan(40);
    }

    @Test
    void texelsBelowTheAlphaCutoffAreSkippedAsIfClear() {
        Texture nearlyClear = solid(0x03FF0000);
        BoxModelRenderer.Part front = box(0, 0, 0.5, 1, 1, 1).texture(BoxModelRenderer.SOUTH, nearlyClear);
        BoxModelRenderer.Part behind = box(0, 0, 0, 1, 1, 0.5).texture(BoxModelRenderer.SOUTH, solid(BLUE));

        assertThat(at(draw(front, behind), 0.8, 0.7, 1)).isEqualTo(Canvas.shade(BLUE, IsometricCube.LEFT_LIGHT));
        assertThat(opaquePixels(draw(front))).as("alone it is not drawn at all").isZero();
    }

    // ------------------------------------------------------------------ transform

    @Test
    void theDefaultTransformIsTheScaleOneTranslateMinusHalfOfAVanillaBlockItem() {
        BoxModelRenderer.Part cube = solidBox(0, 0, 0, 1, 1, 1, RED);

        assertThat(differences(draw(cube), draw(1.0, -0.5, -0.5, -0.5, cube))).isZero();
        int[] box = bounds(draw(cube));
        assertThat((box[0] + box[2] + 1) / 2.0).as("centred horizontally").isCloseTo(SIZE / 2.0,
            org.assertj.core.data.Offset.offset(1.0));
        assertThat((box[1] + box[3] + 1) / 2.0).as("and vertically").isCloseTo(SIZE / 2.0,
            org.assertj.core.data.Offset.offset(1.0));
    }

    @Test
    void theScaleGrowsTheModelAboutTheCentreOfTheSlot() {
        BoxModelRenderer.Part cube = solidBox(0, 0, 0, 1, 1, 1, RED);
        int[] normal = bounds(draw(cube));
        int[] half = bounds(draw(0.5, -0.5, -0.5, -0.5, cube));

        assertThat((double) (half[2] - half[0] + 1)).as("half as wide").isCloseTo((normal[2] - normal[0] + 1) / 2.0,
            org.assertj.core.data.Offset.offset(2.0));
        assertThat((double) (half[3] - half[1] + 1)).as("half as tall").isCloseTo((normal[3] - normal[1] + 1) / 2.0,
            org.assertj.core.data.Offset.offset(2.0));
        assertThat((half[0] + half[2]) / 2.0).as("same centre").isCloseTo((normal[0] + normal[2]) / 2.0,
            org.assertj.core.data.Offset.offset(1.0));
        assertThat((half[1] + half[3]) / 2.0).isCloseTo((normal[1] + normal[3]) / 2.0,
            org.assertj.core.data.Offset.offset(1.0));
    }

    @Test
    void theTranslationMovesTheModelInBlockSpaceBeforeTheViewIsApplied() {
        BoxModelRenderer.Part cube = solidBox(0, 0, 0, 1, 1, 1, RED);
        int[] centred = bounds(draw(cube));
        // One block east shifts a point by (HW, HD) of the slot on the screen, i.e. (28.3, 14.1) pixels at 64.
        int[] east = bounds(draw(1.0, 0.5, -0.5, -0.5, cube));
        // A quarter of a block down (the cube already fills the slot to the top, so only down can be seen).
        int[] down = bounds(draw(1.0, -0.5, -0.75, -0.5, cube));

        double halfWidth = 10 * Math.sqrt(0.5) / 16 * SIZE;
        double edge = 10 * Math.sqrt(0.75) / 16 * SIZE;
        assertThat((double) (east[0] - centred[0])).isCloseTo(halfWidth, org.assertj.core.data.Offset.offset(1.5));
        assertThat((double) (east[1] - centred[1])).isCloseTo(halfWidth / 2, org.assertj.core.data.Offset.offset(1.5));
        assertThat((double) (down[1] - centred[1])).as("a quarter block lower").isCloseTo(edge / 4,
            org.assertj.core.data.Offset.offset(1.5));
        assertThat(down[0]).isEqualTo(centred[0]);
    }

    @Test
    void theTransformIsAppliedAsScaleOfTheTranslatedPoint() {
        // p = scale * (q + t): BuildCraft's facade item values.
        double[] scaled = BoxModelRenderer.project(0.5, 0.5, 0.9, 1.1, -0.3, -0.35, -0.7);
        double[] byHand = BoxModelRenderer.project(1.1 * (0.5 - 0.3), 1.1 * (0.5 - 0.35), 1.1 * (0.9 - 0.7), 1, 0, 0, 0);

        assertThat(scaled[0]).isCloseTo(byHand[0], org.assertj.core.data.Offset.offset(1e-12));
        assertThat(scaled[1]).isCloseTo(byHand[1], org.assertj.core.data.Offset.offset(1e-12));
    }

    @Test
    void aFacadeLikePanelWithScaleAndTranslateIsDrawnWhereTheProjectionSaysItIs() {
        BoxModelRenderer.Part panel = box(0, 0, 0.875, 1, 1, 1).texture(BoxModelRenderer.SOUTH, solid(GREEN))
            .texture(BoxModelRenderer.UP, solid(RED)).texture(BoxModelRenderer.EAST, solid(BLUE));

        Canvas canvas = draw(1.1, -0.3, -0.35, -0.7, panel);

        assertThat(at(canvas, 0.5, 0.5, 1, 1.1, -0.3, -0.35, -0.7)).isEqualTo(Canvas.shade(GREEN, IsometricCube.LEFT_LIGHT));
        assertThat(at(canvas, 0.5, 1, 0.95, 1.1, -0.3, -0.35, -0.7)).isEqualTo(RED);
        assertThat(at(canvas, 1, 0.5, 0.95, 1.1, -0.3, -0.35, -0.7)).isEqualTo(Canvas.shade(BLUE, IsometricCube.RIGHT_LIGHT));
        int[] box = bounds(canvas);
        // The panel's big face sits on the left part of the slot, like the captured facade pictures.
        double[] leftmost = BoxModelRenderer.project(0, 0.5, 1, 1.1, -0.3, -0.35, -0.7);
        double[] rightmost = BoxModelRenderer.project(1, 0.5, 0.875, 1.1, -0.3, -0.35, -0.7);
        assertThat((double) box[0]).isCloseTo(leftmost[0] * SIZE, org.assertj.core.data.Offset.offset(1.5));
        assertThat((double) box[2]).isCloseTo(rightmost[0] * SIZE, org.assertj.core.data.Offset.offset(1.5));
        assertThat(box[2]).as("well short of the right edge of the slot").isLessThan(SIZE * 3 / 4 + 3);
    }

    // ------------------------------------------------------------------ clipping and robustness

    @Test
    void aModelThatOverflowsTheSlotIsClippedToIt() {
        BoxModelRenderer.Part cube = solidBox(0, 0, 0, 1, 1, 1, RED);
        Canvas canvas = new Canvas(80, 80); // bigger than the 64 pixel slot that is drawn into
        BoxModelRenderer.draw(canvas, 64, Collections.singletonList(cube), 4.0, -0.5, -0.5, -0.5);

        assertThat(canvas.pixel(32, 32)).isNotZero();
        assertThat(canvas.pixel(0, 0)).as("a big cube covers the whole slot").isNotZero();
        assertThat(canvas.pixel(63, 63)).isNotZero();
        for (int i = 0; i < 80; i++) {
            assertThat(canvas.pixel(64, i)).as("column past the slot").isZero();
            assertThat(canvas.pixel(i, 64)).as("row past the slot").isZero();
            assertThat(canvas.pixel(79, i)).isZero();
        }
    }

    @Test
    void aModelThatIsEntirelyOutsideTheSlotDrawsNothing() {
        BoxModelRenderer.Part cube = solidBox(0, 0, 0, 1, 1, 1, RED);

        assertThat(opaquePixels(draw(1.0, 10.0, -0.5, -0.5, cube))).isZero();
    }

    @Test
    void nothingIsDrawnWithoutTexturesOrWithDegenerateBoxes() {
        assertThat(opaquePixels(draw(box(0, 0, 0, 1, 1, 1)))).as("no face has a texture").isZero();
        assertThat(opaquePixels(draw(solidBox(0, 0, 0, 0, 1, 1, RED)))).as("a box without volume").isZero();
        assertThat(opaquePixels(draw())).isZero();
    }

    @Test
    void theCornersOfABoxMayBeGivenInAnyOrder() {
        Canvas normal = draw(solidBox(0, 0, 0, 1, 1, 1, RED));
        Canvas swapped = draw(solidBox(1, 1, 1, 0, 0, 0, RED));

        assertThat(differences(normal, swapped)).isZero();
    }

    @Test
    void aNonPositiveScaleIsRejected() {
        assertThatThrownBy(() -> draw(0.0, -0.5, -0.5, -0.5, solidBox(0, 0, 0, 1, 1, 1, RED)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> draw(-1.0, -0.5, -0.5, -0.5, solidBox(0, 0, 0, 1, 1, 1, RED)))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
