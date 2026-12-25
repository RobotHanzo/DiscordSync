package dev.robothanzo.discordsync.core.item;

import dev.robothanzo.discordsync.core.image.ImageCodec;
import dev.robothanzo.discordsync.core.render.BoxModelRenderer;
import dev.robothanzo.discordsync.core.render.TextureLibrary;
import dev.robothanzo.discordsync.core.testsupport.MemoryAssets;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** {@link IconSpec.Kind#MODEL}: the spec API, and how {@link ClassicItemRenderer} draws it. */
class ModelIconTest {

    private static final ItemRenderOptions ICON_ONLY = new ItemRenderOptions(true, false, false, true, 4, 1);
    private static final ItemRenderOptions ICON_AND_TOOLTIP = new ItemRenderOptions(true, true, false, true, 4, 1);
    private static final int RED = 0xFFFF0000;

    private MemoryAssets assets;
    private final ClassicItemRenderer renderer = new ClassicItemRenderer();

    @BeforeEach
    void setUp() {
        int[] grassSide = new int[16 * 16]; // a dirt top part and a clear lower part: the overlay is tinted separately
        int[] overlay = new int[16 * 16];
        int[] pattern = new int[16 * 16];
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                grassSide[y * 16 + x] = 0xFF000000 | (x * 15) << 16 | (y * 15) << 8 | 0x40;
                overlay[y * 16 + x] = y < 4 ? 0xFFB0B0B0 : 0x00000000;
                pattern[y * 16 + x] = 0xFF000000 | (255 - x * 15) << 16 | (y * 15) << 8 | (x * y & 0xFF);
            }
        }
        assets = new MemoryAssets().font()
            .texture("minecraft:blocks/top", 16, 16, 0xFFFF0000)
            .texture("minecraft:blocks/left", 16, 16, 0xFF00FF00)
            .texture("minecraft:blocks/right", 16, 16, 0xFF0000FF)
            .texture("minecraft:items/captured", 16, 16, 0xFFFFFF00)
            .pixels("minecraft:blocks/side", 16, 16, grassSide)
            .pixels("minecraft:blocks/overlay", 16, 16, overlay)
            .pixels("minecraft:blocks/pattern", 16, 16, pattern);
    }

    private TextureLibrary library() {
        return new TextureLibrary(assets);
    }

    private static ItemSnapshot item(IconSpec icon) {
        return ItemSnapshot.builder("test:thing", "Thing").tooltipLine("Thing").icon(icon).build();
    }

    private List<RenderedImage> render(IconSpec icon, ItemRenderOptions options) throws IOException {
        return renderer.render(item(icon), library(), options);
    }

    private ImageCodec.Pixels icon(IconSpec icon) throws IOException {
        List<RenderedImage> images = render(icon, ICON_ONLY);
        assertThat(images).extracting(RenderedImage::fileName).containsExactly("item.png");
        return ImageCodec.decode(images.get(0).png(), 0, 100_000_000);
    }

    private static IconSpec.Layer layer(String name) {
        return IconSpec.Layer.of("minecraft:blocks/" + name);
    }

    // ------------------------------------------------------------------ a unit model is the cube, tint and all

    private void assertModelEqualsCube(double height) throws IOException {
        List<IconSpec.Layer> top = Collections.singletonList(IconSpec.Layer.tinted(0x79C05A, "minecraft:blocks/pattern"));
        List<IconSpec.Layer> side = Arrays.asList(layer("side"), IconSpec.Layer.tinted(0x79C05A, "minecraft:blocks/overlay"));
        List<IconSpec.Layer> right = Collections.singletonList(layer("pattern"));
        IconSpec cube = IconSpec.cube(top, side, right, height);
        IconSpec model = IconSpec.model(IconSpec.Box.of(0, 0, 0, 1, height, 1).topLeftRight(top, side, right));

        ImageCodec.Pixels expected = icon(cube);
        ImageCodec.Pixels actual = icon(model);

        assertThat(actual.width()).isEqualTo(expected.width());
        assertThat(actual.argb()).as("a unit box is drawn exactly like the cube of height " + height)
            .isEqualTo(expected.argb());
    }

    @Test
    void aTintedMultiLayerUnitBoxIsDrawnExactlyLikeTheFullCube() throws Exception {
        assertModelEqualsCube(1.0);
    }

    @Test
    void aTintedMultiLayerHalfBoxIsDrawnExactlyLikeTheHalfCube() throws Exception {
        assertModelEqualsCube(0.5);
    }

    @Test
    void aTintedMultiLayerSixteenthHighBoxIsDrawnExactlyLikeTheThinCube() throws Exception {
        assertModelEqualsCube(0.0625);
    }

    @Test
    void theSameLayersOnAllFacesAreComposedOnceAndShared() throws Exception {
        IconSpec model = IconSpec.model(IconSpec.Box.unit().all(layer("top")));

        ImageCodec.Pixels icon = icon(model);

        // top 1.0, south 0.637 and east 0.435 of the same red, at the usual places of a 64 pixel cube
        assertThat(icon.argb()[16 * 64 + 32]).isEqualTo(0xFFFF0000);
        assertThat(icon.argb()[40 * 64 + 16]).isEqualTo(0xFFA20000);
        assertThat(icon.argb()[40 * 64 + 48]).isEqualTo(0xFF6F0000);
    }

    @Test
    void theTintOfAFaceThatLooksUpIsBrightenedAsTheInventoryLightsIt() throws Exception {
        // 0x40 x 1.32 = 0x54 on top; the same layers on the sides are only darkened
        IconSpec.Layer tinted = IconSpec.Layer.tinted(0x404040, layer("top").candidates().toArray(new String[0]));
        for (IconSpec spec : new IconSpec[] {IconSpec.model(IconSpec.Box.unit().all(tinted)),
            IconSpec.cube(tinted, tinted, tinted)}) {
            ImageCodec.Pixels icon = icon(spec);

            assertThat(icon.argb()[16 * 64 + 32]).as(spec.kind() + " top").isEqualTo(0xFF540000);
            assertThat(icon.argb()[40 * 64 + 16]).as(spec.kind() + " left").isEqualTo(0xFF290000);
            assertThat(icon.argb()[40 * 64 + 48]).as(spec.kind() + " right").isEqualTo(0xFF1C0000);
        }
    }

    @Test
    void theTransformOfTheSpecIsWhatIsDrawn() throws Exception {
        IconSpec panel = IconSpec.model(IconSpec.Box.of(0, 0, 0.875, 1, 1, 1).all(layer("top")));
        IconSpec facade = panel.withTransform(IconSpec.Transform.of(1.1, -0.3, -0.35, -0.7));

        ImageCodec.Pixels centred = icon(panel);
        ImageCodec.Pixels moved = icon(facade);

        assertThat(moved.argb()).isNotEqualTo(centred.argb());
        double[] leftmost = BoxModelRenderer.project(0, 0.5, 1, 1.1, -0.3, -0.35, -0.7);
        int row = (int) (BoxModelRenderer.project(0.5, 0.5, 1, 1.1, -0.3, -0.35, -0.7)[1] * 64);
        int firstOpaque = -1;
        for (int x = 0; x < 64 && firstOpaque < 0; x++) {
            if (moved.argb()[row * 64 + x] >>> 24 != 0) {
                firstOpaque = x;
            }
        }
        assertThat((double) firstOpaque).isCloseTo(leftmost[0] * 64, org.assertj.core.data.Offset.offset(2.0));
    }

    // ------------------------------------------------------------------ what is not drawn

    @Test
    void aModelWithNoResolvableTextureGivesOnlyTheTooltip() throws Exception {
        IconSpec model = IconSpec.model(IconSpec.Box.unit().all(layer("missing")));

        assertThat(render(model, ICON_AND_TOOLTIP)).extracting(RenderedImage::fileName).containsExactly("tooltip.png");
    }

    @Test
    void aModelWithAFaceThatHasNoTextureIsDroppedRatherThanDrawnBroken() throws Exception {
        IconSpec model = IconSpec.model(IconSpec.Box.unit().topLeftRight(layer("top"), layer("missing"), layer("right")));

        assertThat(render(model, ICON_AND_TOOLTIP)).extracting(RenderedImage::fileName).containsExactly("tooltip.png");
    }

    @Test
    void aFaceLeavesOutLaterLayersThatAreMissingButNeedsTheFirstOne() throws Exception {
        // an overlay that is not there is left out: the face is the layers that are
        IconSpec overlayMissing = IconSpec.model(IconSpec.Box.unit().all(layer("top"), layer("missing")));
        assertThat(icon(overlayMissing).argb()[16 * 64 + 32]).isEqualTo(RED);

        // the first layer is what the others are drawn on, and an overlay alone is a wrong picture, not a partial
        // one (a facade of a block whose texture is not there must not show only its grass fringe): the model is not
        // drawn, exactly like a face that has no texture at all, and the captured sprite takes its place. This is the
        // rule of the run time recipes too (InventoryRecipes).
        IconSpec baseMissing = IconSpec.model(IconSpec.Box.unit().all(layer("missing"), layer("overlay")));
        assertThat(render(baseMissing, ICON_AND_TOOLTIP)).extracting(RenderedImage::fileName)
            .containsExactly("tooltip.png");
        ImageCodec.Pixels captured = icon(baseMissing.withFallback(IconSpec.Layer.of("minecraft:items/captured")));
        assertThat(captured.argb()[captured.width() / 2 + captured.height() / 2 * captured.width()])
            .isEqualTo(0xFFFFFF00);
    }

    @Test
    void aFacesFirstLayerMayBeAnyOfItsAlternatives() throws Exception {
        IconSpec model = IconSpec.model(IconSpec.Box.unit().all(
            IconSpec.Layer.of("minecraft:blocks/missing", "minecraft:blocks/top"), layer("overlay")));

        assertThat(render(model, ICON_ONLY)).extracting(RenderedImage::fileName).containsExactly("item.png");
    }

    @Test
    void aModelWithoutBoxesOrFacesDrawsNothing() throws Exception {
        assertThat(render(IconSpec.model(Collections.<IconSpec.Box>emptyList()), ICON_AND_TOOLTIP))
            .extracting(RenderedImage::fileName).containsExactly("tooltip.png");
        assertThat(render(IconSpec.model(IconSpec.Box.unit()), ICON_AND_TOOLTIP))
            .extracting(RenderedImage::fileName).containsExactly("tooltip.png");
    }

    @Test
    void aModelThatComesOutBlankDrawsNothing() throws Exception {
        IconSpec offSlot = IconSpec.model(IconSpec.Box.unit().all(layer("top")))
            .withTransform(IconSpec.Transform.of(1.0, 20.0, -0.5, -0.5));
        assets.texture("minecraft:blocks/clear", 16, 16, 0x00000000);
        IconSpec clear = IconSpec.model(IconSpec.Box.unit().all(layer("clear")));

        assertThat(render(offSlot, ICON_AND_TOOLTIP)).extracting(RenderedImage::fileName).containsExactly("tooltip.png");
        assertThat(render(clear, ICON_AND_TOOLTIP)).extracting(RenderedImage::fileName).containsExactly("tooltip.png");
    }

    // ------------------------------------------------------------------ fallbacks keep working

    @Test
    void aCapturedSpriteFillsInForAModelThatCannotBeDrawn() throws Exception {
        IconSpec model = IconSpec.model(IconSpec.Box.unit().all(layer("missing")))
            .withFallback(IconSpec.Layer.of("minecraft:items/captured"));

        ImageCodec.Pixels icon = icon(model);

        assertThat(icon.argb()[icon.width() / 2 + icon.height() / 2 * icon.width()]).isEqualTo(0xFFFFFF00);
    }

    @Test
    void theModelWinsOverItsFallbackUnlessThePictureIsPreferred() throws Exception {
        IconSpec model = IconSpec.model(IconSpec.Box.unit().all(layer("top")))
            .withFallback(IconSpec.Layer.of("minecraft:items/captured"));

        assertThat(icon(model).argb()[16 * 64 + 32]).isEqualTo(RED);
        assertThat(icon(model.preferringFallback()).argb()[16 * 64 + 32]).isEqualTo(0xFFFFFF00);
    }

    @Test
    void theModelStillDrawsWhenAPreferredSpriteIsNotInstalled() throws Exception {
        IconSpec model = IconSpec.model(IconSpec.Box.unit().all(layer("top")))
            .withFallback(IconSpec.Layer.of("minecraft:items/not_captured")).preferringFallback();

        assertThat(icon(model).argb()[16 * 64 + 32]).isEqualTo(RED);
    }

    @Test
    void fallbacksKeepTheBoxesAndTheTransform() {
        IconSpec.Transform transform = IconSpec.Transform.of(1.1, -0.3, -0.35, -0.7);
        IconSpec model = IconSpec.model(Collections.singletonList(IconSpec.Box.unit().all(layer("top"))), transform);

        IconSpec withFallback = model.withFallback(IconSpec.Layer.of("a:b")).preferringFallback();

        assertThat(withFallback.kind()).isEqualTo(IconSpec.Kind.MODEL);
        assertThat(withFallback.boxes()).isEqualTo(model.boxes());
        assertThat(withFallback.transform()).isSameAs(transform);
        assertThat(withFallback.fallbackFirst()).isTrue();
        assertThat(withFallback.withTransform(IconSpec.Transform.DEFAULT).fallback()).hasSize(1);
    }

    // ------------------------------------------------------------------ cache key

    @Test
    void everythingThatChangesThePictureChangesTheCacheKey() {
        IconSpec.Box base = IconSpec.Box.of(0, 0, 0.875, 1, 1, 1).all(layer("top"));
        String key = item(IconSpec.model(base)).cacheKey();

        assertThat(item(IconSpec.model(IconSpec.Box.of(0, 0, 0.875, 1, 1, 1).all(layer("top")))).cacheKey())
            .as("equal models, equal keys").isEqualTo(key);
        assertThat(item(IconSpec.model(IconSpec.Box.of(0, 0, 0.8125, 1, 1, 1).all(layer("top")))).cacheKey())
            .as("bounds").isNotEqualTo(key);
        assertThat(item(IconSpec.model(IconSpec.Box.of(0, 0, 0.875, 1, 1, 1).all(layer("left")))).cacheKey())
            .as("texture").isNotEqualTo(key);
        assertThat(item(IconSpec.model(IconSpec.Box.of(0, 0, 0.875, 1, 1, 1).all(IconSpec.Layer.tinted(0xFF0000,
            "minecraft:blocks/top")))).cacheKey()).as("tint").isNotEqualTo(key);
        assertThat(item(IconSpec.model(base.without(IconSpec.Face.DOWN))).cacheKey()).as("a missing face")
            .isNotEqualTo(key);
        assertThat(item(IconSpec.model(base.uv(IconSpec.Face.UP, 0, 0, 0.5, 0.5))).cacheKey()).as("uv")
            .isNotEqualTo(key);
        assertThat(item(IconSpec.model(base).withTransform(IconSpec.Transform.of(1.1, -0.5, -0.5, -0.5))).cacheKey())
            .as("scale").isNotEqualTo(key);
        assertThat(item(IconSpec.model(base).withTransform(IconSpec.Transform.of(1.0, -0.5, -0.5, -0.4))).cacheKey())
            .as("translate").isNotEqualTo(key);
        assertThat(item(IconSpec.model(base, base)).cacheKey()).as("another box").isNotEqualTo(key);
        assertThat(item(IconSpec.model(base).withFallback(IconSpec.Layer.of("a:b"))).cacheKey()).as("fallback")
            .isNotEqualTo(key);
    }

    // ------------------------------------------------------------------ the spec API

    @Test
    void aBoxIsImmutableAndEveryBuilderReturnsANewOne() {
        IconSpec.Box empty = IconSpec.Box.of(0, 0, 0, 1, 1, 1);
        IconSpec.Box painted = empty.all(layer("top"));

        for (IconSpec.Face face : IconSpec.Face.values()) {
            assertThat(empty.layers(face)).as("the original is untouched: " + face).isEmpty();
            assertThat(painted.layers(face)).hasSize(1);
        }
        assertThatThrownBy(() -> painted.layers(IconSpec.Face.UP).add(layer("left")))
            .isInstanceOf(UnsupportedOperationException.class);
        assertThat(painted.without(IconSpec.Face.UP).layers(IconSpec.Face.UP)).isEmpty();
        assertThat(painted.layers(IconSpec.Face.UP)).as("without() did not change the original").hasSize(1);
        assertThat(painted.uv(IconSpec.Face.UP)).isNull();
        assertThat(painted.uv(IconSpec.Face.UP, 0, 0, 0.5, 1).uv(IconSpec.Face.UP).u1()).isEqualTo(0.5);
        assertThat(painted.uv(IconSpec.Face.UP)).isNull();
    }

    @Test
    void theBuildersPutTheLayersOnTheFacesTheirNamesSay() {
        IconSpec.Layer a = layer("top");
        IconSpec.Layer b = layer("left");
        IconSpec.Layer c = layer("right");
        IconSpec.Box box = IconSpec.Box.unit();

        IconSpec.Box sides = box.sides(a);
        assertThat(sides.layers(IconSpec.Face.NORTH)).containsExactly(a);
        assertThat(sides.layers(IconSpec.Face.SOUTH)).containsExactly(a);
        assertThat(sides.layers(IconSpec.Face.WEST)).containsExactly(a);
        assertThat(sides.layers(IconSpec.Face.EAST)).containsExactly(a);
        assertThat(sides.layers(IconSpec.Face.UP)).isEmpty();
        assertThat(sides.layers(IconSpec.Face.DOWN)).isEmpty();

        IconSpec.Box three = box.topLeftRight(a, b, c);
        assertThat(three.layers(IconSpec.Face.UP)).containsExactly(a);
        assertThat(three.layers(IconSpec.Face.SOUTH)).as("left").containsExactly(b);
        assertThat(three.layers(IconSpec.Face.EAST)).as("right").containsExactly(c);
        assertThat(three.layers(IconSpec.Face.DOWN)).isEmpty();
        assertThat(three.layers(IconSpec.Face.NORTH)).isEmpty();
        assertThat(three.layers(IconSpec.Face.WEST)).isEmpty();

        IconSpec.Box each = box.faces(a, b, c, a, b, null);
        assertThat(each.layers(IconSpec.Face.DOWN)).containsExactly(a);
        assertThat(each.layers(IconSpec.Face.UP)).containsExactly(b);
        assertThat(each.layers(IconSpec.Face.NORTH)).containsExactly(c);
        assertThat(each.layers(IconSpec.Face.SOUTH)).containsExactly(a);
        assertThat(each.layers(IconSpec.Face.WEST)).containsExactly(b);
        assertThat(each.layers(IconSpec.Face.EAST)).isEmpty();

        IconSpec.Box named = box.top(a).bottom(b).north(c).south(a, b).west(b).east(c);
        assertThat(named.layers(IconSpec.Face.UP)).containsExactly(a);
        assertThat(named.layers(IconSpec.Face.DOWN)).containsExactly(b);
        assertThat(named.layers(IconSpec.Face.NORTH)).containsExactly(c);
        assertThat(named.layers(IconSpec.Face.SOUTH)).containsExactly(a, b);
        assertThat(named.layers(IconSpec.Face.WEST)).containsExactly(b);
        assertThat(named.layers(IconSpec.Face.EAST)).containsExactly(c);

        assertThat(box.face(IconSpec.Face.WEST, Arrays.asList(a, b)).layers(IconSpec.Face.WEST)).containsExactly(a, b);
        assertThat(box.face(IconSpec.Face.WEST, a).face(IconSpec.Face.WEST).layers(IconSpec.Face.WEST))
            .as("no layers clears a face").isEmpty();
    }

    @Test
    void aTopLeftRightBoxKeepsItsCropsAndClearsTheOtherFaces() {
        IconSpec.Box box = IconSpec.Box.unit().all(layer("top")).uv(IconSpec.Face.UP, 0, 0, 1, 0.5)
            .topLeftRight(layer("left"), layer("right"), layer("pattern"));

        assertThat(box.layers(IconSpec.Face.UP).get(0).texture()).isEqualTo("minecraft:blocks/left");
        assertThat(box.layers(IconSpec.Face.DOWN)).isEmpty();
        assertThat(box.uv(IconSpec.Face.UP)).isNotNull();
    }

    @Test
    void theBoundsAreNormalisedAndMustBeFinite() {
        IconSpec.Box box = IconSpec.Box.of(1, 0.5, 0.75, 0, 0, 0.25);

        assertThat(box.x0()).isEqualTo(0);
        assertThat(box.x1()).isEqualTo(1);
        assertThat(box.y0()).isEqualTo(0);
        assertThat(box.y1()).isEqualTo(0.5);
        assertThat(box.z0()).isEqualTo(0.25);
        assertThat(box.z1()).isEqualTo(0.75);
        assertThatThrownBy(() -> IconSpec.Box.of(0, 0, 0, Double.NaN, 1, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> IconSpec.Box.unit().uv(IconSpec.Face.UP, 0, 0, Double.POSITIVE_INFINITY, 1))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aNullLayerIsRejected() {
        assertThatThrownBy(() -> IconSpec.Box.unit().all(layer("top"), null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void theTransformDefaultsToTheVanillaBlockItemAndMustHaveAPositiveScale() {
        IconSpec model = IconSpec.model(IconSpec.Box.unit().all(layer("top")));

        assertThat(model.transform().scale()).isEqualTo(1.0);
        assertThat(model.transform().tx()).isEqualTo(-0.5);
        assertThat(model.transform().ty()).isEqualTo(-0.5);
        assertThat(model.transform().tz()).isEqualTo(-0.5);
        assertThat(IconSpec.Transform.of(1.1, -0.3, -0.35, -0.7).tz()).isEqualTo(-0.7);
        assertThatThrownBy(() -> IconSpec.Transform.of(0, 0, 0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> IconSpec.Transform.of(-1, 0, 0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> IconSpec.Transform.of(1, Double.NaN, 0, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void onlyAModelHasATransformToChange() {
        IconSpec sprite = IconSpec.sprite(layer("top"));

        assertThat(sprite.boxes()).isEmpty();
        assertThat(sprite.transform()).isSameAs(IconSpec.Transform.DEFAULT);
        assertThatThrownBy(() -> sprite.withTransform(IconSpec.Transform.DEFAULT)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> IconSpec.none().withTransform(IconSpec.Transform.DEFAULT))
            .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aModelHasBoxesInsteadOfFacesAndCopiesTheListItIsGiven() {
        IconSpec.Box box = IconSpec.Box.unit().all(layer("top"));
        java.util.ArrayList<IconSpec.Box> list = new java.util.ArrayList<IconSpec.Box>(Collections.singletonList(box));

        IconSpec model = IconSpec.model(list);
        list.clear();

        assertThat(model.kind()).isEqualTo(IconSpec.Kind.MODEL);
        assertThat(model.faces()).isEmpty();
        assertThat(model.boxes()).containsExactly(box);
        assertThatThrownBy(() -> model.boxes().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThat(model.toString()).startsWith("MODEL").contains("scale 1.0");
    }

    @Test
    void theFaceNumbersAreMinecraftsAndTheRendererSees() {
        assertThat(IconSpec.Face.DOWN.index()).isEqualTo(BoxModelRenderer.DOWN).isEqualTo(0);
        assertThat(IconSpec.Face.UP.index()).isEqualTo(BoxModelRenderer.UP).isEqualTo(1);
        assertThat(IconSpec.Face.NORTH.index()).isEqualTo(BoxModelRenderer.NORTH).isEqualTo(2);
        assertThat(IconSpec.Face.SOUTH.index()).isEqualTo(BoxModelRenderer.SOUTH).isEqualTo(3);
        assertThat(IconSpec.Face.WEST.index()).isEqualTo(BoxModelRenderer.WEST).isEqualTo(4);
        assertThat(IconSpec.Face.EAST.index()).isEqualTo(BoxModelRenderer.EAST).isEqualTo(5);
    }

    @Test
    void aModelThatOverflowsTheSlotIsClippedToTheSlotNotTheRoomForTheCount() throws Exception {
        // The icon of a stack is 18 game pixels wide to leave room for the count, but the model only fills the 16 pixel
        // slot, even when it is scaled to be much larger.
        IconSpec model = IconSpec.model(IconSpec.Box.unit().all(layer("top")))
            .withTransform(IconSpec.Transform.of(4.0, -0.5, -0.5, -0.5));
        ItemSnapshot stack = ItemSnapshot.builder("test:thing", "Thing").count(2).icon(model).build();

        List<RenderedImage> images = renderer.render(stack, library(), ICON_ONLY);
        ImageCodec.Pixels icon = ImageCodec.decode(images.get(0).png(), 0, 100_000_000);

        assertThat(icon.width()).isEqualTo(18 * 4);
        assertThat(icon.argb()[0]).as("the slot is full").isNotZero();
        assertThat(icon.argb()[10 * icon.width() + 70]).as("above the count, right of the slot").isZero();
        assertThat(icon.argb()[70 * icon.width() + 10]).as("below the slot, left of the count").isZero();
    }

    // ------------------------------------------------------------------ flat quads

    private static IconSpec sheetOnTop(IconSpec.Face light, String texture) {
        return IconSpec.model().withQuads(Collections.singletonList(IconSpec.Quad.of(light,
            Collections.singletonList(layer(texture)), new double[] {0, 1, 0, 0, 0}, new double[] {0, 1, 1, 0, 1},
            new double[] {1, 1, 1, 1, 1}, new double[] {1, 1, 0, 1, 0})));
    }

    @Test
    void aQuadLyingOnTheTopIsDrawnLikeTheTopFaceOfABox() throws Exception {
        IconSpec box = IconSpec.model(IconSpec.Box.unit()
            .face(IconSpec.Face.UP, Collections.singletonList(layer("pattern"))));

        assertThat(icon(sheetOnTop(IconSpec.Face.UP, "pattern")).argb()).isEqualTo(icon(box).argb());
    }

    @Test
    void aGlowingQuadKeepsTheColourOfItsTexture() throws Exception {
        assertThat(icon(sheetOnTop(null, "right")).argb()).containsOnly(0, 0xFF0000FF);
        assertThat(icon(sheetOnTop(IconSpec.Face.EAST, "right")).argb()).doesNotContain(0xFF0000FF);
    }
}
