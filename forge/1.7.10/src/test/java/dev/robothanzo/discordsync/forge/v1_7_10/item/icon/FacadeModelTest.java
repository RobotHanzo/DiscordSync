package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.assets.AssetSource;
import dev.robothanzo.discordsync.core.image.ImageCodec;
import dev.robothanzo.discordsync.core.item.ClassicItemRenderer;
import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.core.item.IconSpec.Box;
import dev.robothanzo.discordsync.core.item.IconSpec.Face;
import dev.robothanzo.discordsync.core.item.IconSpec.Layer;
import dev.robothanzo.discordsync.core.item.ItemRenderOptions;
import dev.robothanzo.discordsync.core.item.ItemSnapshot;
import dev.robothanzo.discordsync.core.item.RenderedImage;
import dev.robothanzo.discordsync.core.render.BoxModelRenderer;
import dev.robothanzo.discordsync.core.render.TextureLibrary;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The shape of a facade. The numbers pinned here are BuildCraft's ({@code FacadeItemRenderer}, {@code CoreConstants},
 * {@code TransportConstants}); the pixel checks are what captured facades of the GregTech New Horizons client look like.
 */
class FacadeModelTest {

    private static final double EPS = 1e-9;
    private static final String PIPE = "buildcrafttransport:blocks/pipes/pipeStructureCobblestone";
    private static final int HOST_COLOR = 0xFFC08040;
    private static final int PIPE_COLOR = 0xFF2080FF;

    private static List<Layer> layers(String name) {
        return Collections.singletonList(Layer.of("t:blocks/" + name));
    }

    private static FacadeModel.Host host() {
        return FacadeModel.Host.of(layers("top"), layers("south"), layers("east"));
    }

    private static String name(Layer layer) {
        return layer.candidates().get(0);
    }

    private static void assertBounds(Box box, double x0, double y0, double z0, double x1, double y1, double z1) {
        assertThat(new double[] {box.x0(), box.y0(), box.z0(), box.x1(), box.y1(), box.z1()})
            .containsExactly(new double[] {x0, y0, z0, x1, y1, z1}, org.assertj.core.data.Offset.offset(EPS));
    }

    private static boolean drawn(Box box, Face face) {
        return !box.layers(face).isEmpty();
    }

    // ------------------------------------------------------------------ solid

    @Test
    void aSolidFacadeIsOnePanelTwoSixteenthsThickOnTheInventoryTransform() {
        IconSpec spec = FacadeModel.of(host(), false, false);

        assertThat(spec.kind()).isEqualTo(IconSpec.Kind.MODEL);
        assertThat(spec.transform().scale()).isEqualTo(1.1);
        assertThat(spec.transform().tx()).isEqualTo(-0.3);
        assertThat(spec.transform().ty()).isEqualTo(-0.35);
        assertThat(spec.transform().tz()).isEqualTo(-0.7);
        assertThat(spec.boxes()).hasSize(1);
        Box panel = spec.boxes().get(0);
        assertBounds(panel, 0, 0, 0.875, 1, 1, 1);
        assertThat(name(panel.layers(Face.UP).get(0))).isEqualTo("t:blocks/top");
        assertThat(name(panel.layers(Face.SOUTH).get(0))).isEqualTo("t:blocks/south");
        assertThat(name(panel.layers(Face.EAST).get(0))).isEqualTo("t:blocks/east");
    }

    @Test
    void onlyTheSidesTheInventoryViewSeesAreDrawn() {
        // The captured glass facades show no trace of the far sides, so they are not drawn at all.
        for (IconSpec spec : Arrays.asList(FacadeModel.of(host(), false, true), FacadeModel.of(host(), true, true))) {
            for (Box box : spec.boxes()) {
                assertThat(box.layers(Face.DOWN)).isEmpty();
                assertThat(box.layers(Face.NORTH)).isEmpty();
                assertThat(box.layers(Face.WEST)).isEmpty();
            }
        }
    }

    @Test
    void aSideNeedsAtLeastOneLayer() {
        assertThatThrownBy(() -> FacadeModel.Host.of(layers("top"), Collections.<Layer>emptyList(), layers("east")))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FacadeModel.Host.uniform(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aUniformHostShowsTheSamePictureOnEverySide() {
        Box panel = FacadeModel.of(FacadeModel.Host.uniform(layers("all")), false, false).boxes().get(0);

        for (Face face : new Face[] {Face.UP, Face.SOUTH, Face.EAST}) {
            assertThat(name(panel.layers(face).get(0))).isEqualTo("t:blocks/all");
        }
    }

    // ------------------------------------------------------------------ the stub of the structure pipe

    @Test
    void aSolidFacadeOnAnOpaqueHostHasTheStructurePipeStubBehindIt() {
        IconSpec spec = FacadeModel.of(host(), false, true);

        assertThat(spec.boxes()).hasSize(2);
        Box stub = spec.boxes().get(0);
        // PIPE_MIN..PIPE_MAX in x and y, PIPE_MIN..PIPE_MAX - 1/16 in z, moved by +0.25 along z.
        assertBounds(stub, 0.25, 0.25, 0.5, 0.75, 0.75, 0.9375);
        assertBounds(spec.boxes().get(1), 0, 0, 0.875, 1, 1, 1);
        for (Face face : new Face[] {Face.UP, Face.SOUTH, Face.EAST}) {
            assertThat(name(stub.layers(face).get(0))).isEqualTo(PIPE);
        }
    }

    @Test
    void theStubCropsItsTextureByTheBoundsTheRendererHadBeforeTheMove() {
        Box stub = FacadeModel.of(host(), false, true).boxes().get(0);

        // The render bounds were z 0.25..0.6875, whatever the translation did afterwards.
        IconSpec.Uv top = stub.uv(Face.UP);
        assertThat(new double[] {top.u0(), top.v0(), top.u1(), top.v1()})
            .containsExactly(new double[] {0.25, 0.25, 0.75, 0.6875}, org.assertj.core.data.Offset.offset(EPS));
        IconSpec.Uv east = stub.uv(Face.EAST);
        assertThat(new double[] {east.u0(), east.v0(), east.u1(), east.v1()})
            .containsExactly(new double[] {0.25, 0.25, 0.6875, 0.75}, org.assertj.core.data.Offset.offset(EPS));
        assertThat(stub.uv(Face.SOUTH)).as("the south face keeps the default crop of its box").isNull();
    }

    @Test
    void aGlassLikeHostHasNoStub() {
        IconSpec spec = FacadeModel.of(host(), false, false);

        assertThat(spec.boxes()).hasSize(1);
    }

    @Test
    void aHollowFacadeNeverHasAStub() {
        IconSpec spec = FacadeModel.of(host(), true, true);

        for (Box box : spec.boxes()) {
            for (Face face : Face.values()) {
                for (Layer layer : box.layers(face)) {
                    assertThat(name(layer)).isNotEqualTo(PIPE);
                }
            }
        }
    }

    // ------------------------------------------------------------------ hollow

    @Test
    void aHollowFacadeIsTheFourBarsAroundAHalfByHalfHole() {
        IconSpec spec = FacadeModel.of(host(), true, false);

        assertThat(spec.boxes()).hasSize(6);
        // bottom row, top row, west column, east column, bottom bar, top bar
        assertBounds(spec.boxes().get(0), 0, 0, 0.875, 1, 0.25, 1);
        assertBounds(spec.boxes().get(1), 0, 0.75, 0.875, 1, 1, 1);
        assertBounds(spec.boxes().get(2), 0, 0, 0.875, 0.25, 1, 1);
        assertBounds(spec.boxes().get(3), 0.75, 0, 0.875, 1, 1, 1);
        assertBounds(spec.boxes().get(4), 0.25, 0, 0.875, 0.75, 0.25, 1);
        assertBounds(spec.boxes().get(5), 0.25, 0.75, 0.875, 0.75, 1, 1);
    }

    @Test
    void theHoleIsLinedWithTheFacesTheRendererDrawsAtItsEdges() {
        List<Box> boxes = FacadeModel.of(host(), true, false).boxes();

        // top faces: the outside of the top row and the floor of the hole (the bottom row's top)
        assertThat(drawn(boxes.get(0), Face.UP)).isTrue();
        assertThat(drawn(boxes.get(1), Face.UP)).isTrue();
        // the columns show their south face and their east face (the east side of the panel, and the wall of the hole)
        for (int column : new int[] {2, 3}) {
            assertThat(drawn(boxes.get(column), Face.SOUTH)).isTrue();
            assertThat(drawn(boxes.get(column), Face.EAST)).isTrue();
            assertThat(drawn(boxes.get(column), Face.UP)).isFalse();
        }
        // the bars show their south face only
        for (int bar : new int[] {4, 5}) {
            assertThat(drawn(boxes.get(bar), Face.SOUTH)).isTrue();
            assertThat(drawn(boxes.get(bar), Face.EAST)).isFalse();
            assertThat(drawn(boxes.get(bar), Face.UP)).isFalse();
        }
    }

    @Test
    void theSideBarsAreNotMirrored() {
        // BuildCraft sets a flag called flipTexture while it draws them, but the captured frames show the plain texture.
        for (Box column : Arrays.asList(FacadeModel.of(host(), true, false).boxes().get(2),
            FacadeModel.of(host(), true, false).boxes().get(3))) {
            assertThat(column.uv(Face.SOUTH)).isNull();
        }
    }

    // ------------------------------------------------------------------ lighting and tints

    @Test
    void theFacadeLightsItsSidesLikeTheGuiDoesNotLikeAWorld() {
        Box panel = FacadeModel.of(host(), false, false).boxes().get(0);

        assertThat(panel.layers(Face.UP).get(0).tint()).as("a white top lit by 1.32 is clamped back to white").isLessThan(0);
        // south: 0.6366 where the core draws 0.8, east: 0.4347 where it draws 0.6
        int south = panel.layers(Face.SOUTH).get(0).tint();
        int east = panel.layers(Face.EAST).get(0).tint();
        assertThat(south >> 16 & 0xFF).isBetween(202, 204);
        assertThat(south >> 16 & 0xFF).isEqualTo(south >> 8 & 0xFF).isEqualTo(south & 0xFF);
        assertThat(east >> 16 & 0xFF).isBetween(184, 186);
    }

    @Test
    void aHostTintIsLitUpOnTheTopAndDarkenedOnTheSides() {
        List<Layer> tinted = Collections.singletonList(Layer.tinted(0x80A0FF, "t:blocks/tinted"));
        Box panel = FacadeModel.of(FacadeModel.Host.uniform(tinted), false, false).boxes().get(0);

        // 1.32 on each channel, at most 255: 0x80 -> 0xA9, 0xA0 -> 0xD3, 0xFF stays
        assertThat(panel.layers(Face.UP).get(0).tint()).isEqualTo(0xA9D3FF);
        int south = panel.layers(Face.SOUTH).get(0).tint();
        assertThat(south >> 16 & 0xFF).isBetween(0x80 * 795 / 1000 - 1, 0x80 * 797 / 1000 + 1);
        assertThat(south & 0xFF).isBetween(0xFF * 795 / 1000 - 1, 0xFF * 797 / 1000 + 1);
        assertThat(name(panel.layers(Face.SOUTH).get(0))).isEqualTo("t:blocks/tinted");
    }

    /** The brightness a layer ends up with on a side: the tint's channel, times what the core's renderer multiplies. */
    private static double drawn(Layer layer, int shift, double core) {
        int tint = layer.tint();
        return (tint < 0 ? 255 : tint >> shift & 0xFF) / 255.0 * core;
    }

    @Test
    void aDarkTintedTopIsBrighterThanTheCoreDrawsItAsInTheGame() {
        // leaf green 0x48B518 is dark on the red and blue channels: the game lights the top by 1.32 on all of them
        List<Layer> leaves = Collections.singletonList(Layer.tinted(0x48B518, "t:blocks/leaves"));
        Box panel = FacadeModel.of(FacadeModel.Host.uniform(leaves), false, false).boxes().get(0);
        Layer top = panel.layers(Face.UP).get(0);
        Layer south = panel.layers(Face.SOUTH).get(0);

        assertThat(top.tint()).isEqualTo((int) Math.round(0x48 * 1.32) << 16 | (int) Math.round(0xB5 * 1.32) << 8
            | (int) Math.round(0x18 * 1.32));
        for (int shift : new int[] {16, 8, 0}) {
            // what the real facade shows: top / south = 1.32 / 0.6366 = 2.07 on a channel the clamp does not touch
            double ratio = drawn(top, shift, FacadeModel.CORE_TOP) / drawn(south, shift, FacadeModel.CORE_SOUTH);
            assertThat(ratio).as("top over south, channel at shift " + shift).isBetween(2.04, 2.12);
        }
    }

    @Test
    void aTopThatTheLightingWouldPushPastWhiteIsClampedPerChannel() {
        List<Layer> bright = FacadeModel.shade(Collections.singletonList(Layer.tinted(0xF0A040, "t:blocks/b")),
            FacadeModel.LIGHT_TOP, FacadeModel.CORE_TOP);

        // 0xF0 and 0xA0 * 1.32 would be 316 and 211: the first is clamped, the second is not
        assertThat(bright.get(0).tint()).isEqualTo(0xFF << 16 | 0xD3 << 8 | 0x54);
    }

    @Test
    void anUntintedTopStaysUntinted() {
        List<Layer> plain = layers("plain");

        assertThat(FacadeModel.shade(plain, FacadeModel.LIGHT_TOP, FacadeModel.CORE_TOP).get(0)).isSameAs(plain.get(0));
        // and on the sides, where the light is below the core's, white becomes the grey the game shows
        assertThat(FacadeModel.shade(plain, FacadeModel.LIGHT_SOUTH, FacadeModel.CORE_SOUTH).get(0).tint())
            .isBetween(0xCACACA, 0xCCCCCC);
    }

    @Test
    void aFlatTintedLayerIsShadedAndOnlyARealTileOfASheetIsNot() {
        // GregTech's icon sets are ordinary (tinted) layers; only a Layer.tile is a cut out of a sheet
        Layer metal = Layer.tinted(0x373737, "gt:blocks/materialicons/METALLIC/frameGt");
        Layer sheetTile = Layer.tile(4, 4, 5, "t:blocks/sheet");

        List<Layer> shaded = FacadeModel.shade(Arrays.asList(metal, sheetTile), FacadeModel.LIGHT_TOP, FacadeModel.CORE_TOP);

        assertThat(shaded.get(0).tint()).isEqualTo(0x49 << 16 | 0x49 << 8 | 0x49);
        assertThat(shaded.get(1)).isSameAs(sheetTile);
    }

    @Test
    void aTileOfATextureSheetIsLeftAlone() {
        Layer tile = Layer.tile(2, 2, 3, "t:blocks/sheet");
        Box panel = FacadeModel.of(FacadeModel.Host.uniform(Collections.singletonList(tile)), false, false).boxes().get(0);

        assertThat(panel.layers(Face.SOUTH).get(0)).isSameAs(tile);
    }

    // ------------------------------------------------------------------ drawn

    private static AssetSource assets(Map<String, byte[]> files) {
        return new AssetSource() {
            @Override
            public Optional<byte[]> read(String path) {
                return Optional.ofNullable(files.get(path));
            }
        };
    }

    private static void texture(Map<String, byte[]> files, String location, int argb) throws IOException {
        int[] pixels = new int[16 * 16];
        Arrays.fill(pixels, argb);
        files.put(TextureLibrary.pathOf(location), ImageCodec.encodePng(pixels, 16, 16));
    }

    /** The renderer insists on a font sheet even for an icon without text: a block of 5 by 7 pixels for each glyph. */
    private static void font(Map<String, byte[]> files) throws IOException {
        int[] sheet = new int[128 * 128];
        for (int c = 33; c < 127; c++) {
            for (int y = 0; y < 7; y++) {
                for (int x = 0; x < 5; x++) {
                    sheet[(c / 16 * 8 + y) * 128 + c % 16 * 8 + x] = 0xFFFFFFFF;
                }
            }
        }
        files.put(TextureLibrary.pathOf("minecraft:font/ascii"), ImageCodec.encodePng(sheet, 128, 128));
    }

    private static ImageCodec.Pixels draw(IconSpec spec) throws IOException {
        Map<String, byte[]> files = new HashMap<String, byte[]>();
        texture(files, "t:blocks/top", HOST_COLOR);
        texture(files, "t:blocks/south", HOST_COLOR);
        texture(files, "t:blocks/east", HOST_COLOR);
        texture(files, PIPE, PIPE_COLOR);
        font(files);
        ItemSnapshot item = ItemSnapshot.builder("bc:facade", "Facade").icon(spec).build();
        List<RenderedImage> images = new ClassicItemRenderer().render(item, new TextureLibrary(assets(files)),
            new ItemRenderOptions(true, false, false, true, 4, 1));
        assertThat(images).hasSize(1);
        return ImageCodec.decode(images.get(0).png(), 0, 100_000_000);
    }

    /** left, top, right, bottom of the pixels that are at least {@code minAlpha} opaque. */
    private static int[] bounds(ImageCodec.Pixels pixels, int minAlpha) {
        int left = Integer.MAX_VALUE;
        int top = Integer.MAX_VALUE;
        int right = -1;
        int bottom = -1;
        int[] argb = pixels.argb();
        for (int y = 0; y < pixels.height(); y++) {
            for (int x = 0; x < pixels.width(); x++) {
                if ((argb[y * pixels.width() + x] >>> 24) >= minAlpha) {
                    left = Math.min(left, x);
                    top = Math.min(top, y);
                    right = Math.max(right, x);
                    bottom = Math.max(bottom, y);
                }
            }
        }
        return new int[] {left, top, right, bottom};
    }

    /**
     * A captured picture is rasterised by sampling pixel centres, this renderer takes 2 by 2 samples per pixel, so an
     * edge pixel is in one and only partly in the other. The captured outline therefore lies between the pixels that are
     * touched at all and the ones that are mostly covered.
     */
    private static void assertSilhouette(ImageCodec.Pixels pixels, int left, int top, int right, int bottom) {
        int[] touched = bounds(pixels, 1);
        int[] mostly = bounds(pixels, 128);
        assertThat(touched[0]).as("left, touched").isLessThanOrEqualTo(left);
        assertThat(mostly[0]).as("left, mostly covered").isGreaterThanOrEqualTo(left);
        assertThat(touched[1]).as("top, touched").isLessThanOrEqualTo(top);
        assertThat(mostly[1]).as("top, mostly covered").isGreaterThanOrEqualTo(top);
        assertThat(touched[2]).as("right, touched").isGreaterThanOrEqualTo(right);
        assertThat(mostly[2]).as("right, mostly covered").isLessThanOrEqualTo(right);
        assertThat(touched[3]).as("bottom, touched").isGreaterThanOrEqualTo(bottom);
        assertThat(mostly[3]).as("bottom, mostly covered").isLessThanOrEqualTo(bottom);
    }

    private static int opaque(ImageCodec.Pixels pixels) {
        int count = 0;
        for (int argb : pixels.argb()) {
            if ((argb >>> 24) >= 128) {
                count++;
            }
        }
        return count;
    }

    /** The pipe's blue where the host's brown is (the host has more red than blue, the pipe more blue than red). */
    private static int pipePixels(ImageCodec.Pixels pixels) {
        int count = 0;
        for (int argb : pixels.argb()) {
            if ((argb >>> 24) >= 128 && (argb & 0xFF) > (argb >> 16 & 0xFF)) {
                count++;
            }
        }
        return count;
    }

    @Test
    void aSolidFacadeCoversTheSilhouetteOfACapturedOne() throws IOException {
        // A captured solid facade of an opaque host (planks, stone, cobblestone...) spans pixels 13..51 by 5..60 of the
        // 64 pixel icon and has 1565 pixels that are at least half opaque; without the stub (glass hosts, hollow
        // frames) it spans 13..47 by 5..60.
        ImageCodec.Pixels withStub = draw(FacadeModel.of(host(), false, true));
        ImageCodec.Pixels withoutStub = draw(FacadeModel.of(host(), false, false));

        assertThat(withStub.width()).isEqualTo(64);
        assertSilhouette(withStub, 13, 5, 51, 60);
        assertSilhouette(withoutStub, 13, 5, 47, 60);
        assertThat(opaque(withStub)).as("edge pixels differ by the sampling rule").isBetween(1565 * 95 / 100, 1565 * 105 / 100);
    }

    @Test
    void theStubIsWhatSticksOutToTheRightOfThePanel() throws IOException {
        ImageCodec.Pixels withStub = draw(FacadeModel.of(host(), false, true));
        ImageCodec.Pixels withoutStub = draw(FacadeModel.of(host(), false, false));

        assertThat(pipePixels(withoutStub)).as("no pipe pixels without the stub").isZero();
        int pipe = pipePixels(withStub);
        assertThat(pipe).as("about 90 pixels east of the panel, as in a captured facade").isBetween(60, 140);
        // and all of them are right of the panel's own east edge at the same height
        int width = withStub.width();
        int[] argb = withStub.argb();
        int[] panelRight = bounds(withoutStub, 128);
        int beyond = 0;
        for (int y = 0; y < withStub.height(); y++) {
            for (int x = panelRight[2] + 1; x < width; x++) {
                if ((argb[y * width + x] >>> 24) >= 128) {
                    beyond++;
                }
            }
        }
        assertThat(beyond).isGreaterThan(0);
    }

    @Test
    void aHollowFacadeIsClearWhereASolidOneIsNot() throws IOException {
        IconSpec solid = FacadeModel.of(host(), false, false);
        IconSpec hollow = FacadeModel.of(host(), true, false);
        // the middle of the panel's south face, which the hole opens
        double[] middle = BoxModelRenderer.project(0.5, 0.5, 1.0, 1.1, -0.3, -0.35, -0.7);

        ImageCodec.Pixels solidPixels = draw(solid);
        ImageCodec.Pixels hollowPixels = draw(hollow);

        int x = (int) Math.floor(middle[0] * 64);
        int y = (int) Math.floor(middle[1] * 64);
        assertThat(solidPixels.argb()[y * 64 + x] >>> 24).isEqualTo(255);
        assertThat(hollowPixels.argb()[y * 64 + x] >>> 24).isEqualTo(0);
        // a captured hollow planks facade has 1268 pixels that are at least half opaque, and spans 13..47 by 5..60
        assertSilhouette(hollowPixels, 13, 5, 47, 60);
        assertThat(opaque(hollowPixels)).isBetween(1268 * 95 / 100, 1268 * 105 / 100);
    }
}
