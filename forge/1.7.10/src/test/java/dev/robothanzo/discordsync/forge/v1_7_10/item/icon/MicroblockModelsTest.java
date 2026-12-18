package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.core.item.IconSpec.Box;
import dev.robothanzo.discordsync.core.item.IconSpec.Face;
import dev.robothanzo.discordsync.core.item.IconSpec.Layer;
import dev.robothanzo.discordsync.forge.v1_7_10.item.icon.MicroblockModels.Host;
import dev.robothanzo.discordsync.forge.v1_7_10.item.icon.MicroblockModels.Variant;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.offset;

/** The geometry and the light of the microblock shapes, which need no Minecraft. */
class MicroblockModelsTest {

    private static final double EPS = 1e-9;

    private static final Layer TOP = Layer.of("minecraft:blocks/stone_top");
    private static final Layer LEFT = Layer.of("minecraft:blocks/stone_left");
    private static final Layer RIGHT = Layer.of("minecraft:blocks/stone_right");

    private static Host plain() {
        return Host.of(IconSpec.cube(TOP, LEFT, RIGHT), Variant.PLAIN);
    }

    private static List<Box> boxes(int shape, Host host) {
        return MicroblockModels.model(shape, host).boxes();
    }

    private static void assertBounds(Box box, double x0, double y0, double z0, double x1, double y1, double z1) {
        assertThat(new double[] {box.x0(), box.y0(), box.z0(), box.x1(), box.y1(), box.z1()})
            .containsExactly(new double[] {x0, y0, z0, x1, y1, z1}, offset(EPS));
    }

    // ------------------------------------------------------------------ the shapes

    @Test
    void shapesAreTheDamageValuesZeroToThree() {
        assertThat(MicroblockModels.isShape(0)).isTrue();
        assertThat(MicroblockModels.isShape(3)).isTrue();
        assertThat(MicroblockModels.isShape(-1)).isFalse();
        assertThat(MicroblockModels.isShape(4)).isFalse();
        assertThat(MicroblockModels.model(4, plain())).isNull();
        assertThat(MicroblockModels.model(-1, plain())).isNull();
    }

    @Test
    void noHostGivesNoModel() {
        assertThat(MicroblockModels.model(MicroblockModels.PIPE_JACKET, null)).isNull();
    }

    @Test
    void modelsUseTheVanillaBlockTransform() {
        IconSpec spec = MicroblockModels.model(MicroblockModels.WALL, plain());
        assertThat(spec.kind()).isEqualTo(IconSpec.Kind.MODEL);
        assertThat(spec.transform()).isEqualTo(IconSpec.Transform.DEFAULT);
    }

    @Test
    void pipeJacketIsABoxWithAPatchOfWoolOnItsEastEnd() {
        List<Box> boxes = boxes(MicroblockModels.PIPE_JACKET, plain());
        assertThat(boxes).hasSize(2);
        assertBounds(boxes.get(0), 0.2, 0.25, 0.25, 0.8, 0.75, 0.75);
        assertBounds(boxes.get(1), 0.1995, 0.4, 0.4, 0.8005, 0.6, 0.6);
        Box wool = boxes.get(1);
        for (Face face : Face.values()) {
            if (face == Face.EAST) {
                assertThat(wool.layers(face)).hasSize(1);
                assertThat(wool.layers(face).get(0).candidates()).containsExactly(MicroblockModels.WOOL);
            } else {
                assertThat(wool.layers(face)).as(face.name()).isEmpty();
            }
        }
    }

    @Test
    void fenceIsAPostAndFourBars() {
        List<Box> boxes = boxes(MicroblockModels.FENCE, plain());
        assertThat(boxes).hasSize(5);
        assertBounds(boxes.get(0), 0.375, 0.0, 0.375, 0.625, 1.0, 0.625);
        assertBounds(boxes.get(1), 0.4375, 0.75, 0.0, 0.5625, 0.9375, 0.375);
        assertBounds(boxes.get(2), 0.4375, 0.75, 0.625, 0.5625, 0.9375, 1.0);
        assertBounds(boxes.get(3), 0.4375, 0.375, 0.0, 0.5625, 0.5625, 0.375);
        assertBounds(boxes.get(4), 0.4375, 0.375, 0.625, 0.5625, 0.5625, 1.0);
    }

    @Test
    void wallIsAPostAndTwoArms() {
        List<Box> boxes = boxes(MicroblockModels.WALL, plain());
        assertThat(boxes).hasSize(3);
        assertBounds(boxes.get(0), 0.25, 0.0, 0.25, 0.75, 1.0, 0.75);
        assertBounds(boxes.get(1), 0.3125, 0.0, 0.0, 0.6875, 0.8125, 0.25);
        assertBounds(boxes.get(2), 0.3125, 0.0, 0.75, 0.6875, 0.8125, 1.0);
    }

    @Test
    void onlyTheFacesTowardsTheViewerAreDrawn() {
        // the game culls the others, so a glass host shows the sky behind it and not the unseen faces
        for (int shape : new int[] {MicroblockModels.PIPE_JACKET, MicroblockModels.FENCE, MicroblockModels.WALL,
            MicroblockModels.SPHERE}) {
            for (Box box : boxes(shape, plain())) {
                assertThat(box.layers(Face.DOWN)).isEmpty();
                assertThat(box.layers(Face.NORTH)).isEmpty();
                assertThat(box.layers(Face.WEST)).isEmpty();
            }
        }
        Box post = boxes(MicroblockModels.WALL, plain()).get(0);
        assertThat(post.layers(Face.UP)).isNotEmpty();
        assertThat(post.layers(Face.SOUTH)).isNotEmpty();
        assertThat(post.layers(Face.EAST)).isNotEmpty();
    }

    @Test
    void aCuboidShowsTheHostsTopOnTopItsLeftOnTheSouthAndItsRightOnTheEast() {
        Box post = boxes(MicroblockModels.FENCE, plain()).get(0);
        assertThat(post.layers(Face.UP).get(0).candidates()).containsExactly("minecraft:blocks/stone_top");
        assertThat(post.layers(Face.SOUTH).get(0).candidates()).containsExactly("minecraft:blocks/stone_left");
        assertThat(post.layers(Face.EAST).get(0).candidates()).containsExactly("minecraft:blocks/stone_right");
    }

    // ------------------------------------------------------------------ the sphere

    @Test
    void sphereIsAStackOfEightSlicesOfThreeBoxes() {
        List<Box> boxes = boxes(MicroblockModels.SPHERE, plain());
        assertThat(boxes).hasSize(3 * 2 * MicroblockModels.SLABS_PER_HALF);
        double bottom = Double.MAX_VALUE;
        double top = -Double.MAX_VALUE;
        for (Box box : boxes) {
            bottom = Math.min(bottom, box.y0());
            top = Math.max(top, box.y1());
            // centred on the middle of the block and no wider than the sphere's radius
            assertThat(box.x0() + box.x1()).isCloseTo(1.0, offset(EPS));
            assertThat(box.z0() + box.z1()).isCloseTo(1.0, offset(EPS));
            assertThat(box.x1() - 0.5).isLessThanOrEqualTo(0.375 + EPS);
            assertThat(box.z1() - 0.5).isLessThanOrEqualTo(0.375 + EPS);
        }
        // PartSphere: the rows of facets stop at h / 2 * r from the middle, with r = 0.375 and h = 1.35
        assertThat(bottom).isCloseTo(0.5 - 0.375 * 1.35 / 2, offset(EPS));
        assertThat(top).isCloseTo(0.5 + 0.375 * 1.35 / 2, offset(EPS));
    }

    @Test
    void sphereIsWidestAtTheEquatorAndNarrowestAtTheCaps() {
        List<Box> boxes = boxes(MicroblockModels.SPHERE, plain());
        // the three boxes of a slice come first: square, east-west bar, north-south bar
        double lowest = boxes.get(1).x1() - boxes.get(1).x0();
        double nearEquator = boxes.get(3 * (MicroblockModels.SLABS_PER_HALF - 1) + 1).x1()
            - boxes.get(3 * (MicroblockModels.SLABS_PER_HALF - 1) + 1).x0();
        double highest = boxes.get(boxes.size() - 2).x1() - boxes.get(boxes.size() - 2).x0();
        assertThat(nearEquator).isGreaterThan(lowest);
        assertThat(nearEquator).isGreaterThan(highest);
        assertThat(lowest).isCloseTo(highest, offset(EPS));
        // the cap is an octagon of circumradius r * sqrt(1 - h^2 / 4), and no slice reaches past the equator's 0.375
        assertThat(MicroblockModels.CAP_RADIUS).isCloseTo(0.375 * Math.sqrt(1 - 1.35 * 1.35 / 4), offset(EPS));
        assertThat(highest / 2).isLessThan(MicroblockModels.CAP_RADIUS * 1.2);
    }

    @Test
    void sphereHasTheHostsTopOnlyOnItsCap() {
        List<Box> boxes = boxes(MicroblockModels.SPHERE, plain());
        int slabs = 2 * MicroblockModels.SLABS_PER_HALF;
        double topColour = boxes.get(3 * (slabs - 1)).layers(Face.UP).get(0).tint();
        double treadColour = boxes.get(0).layers(Face.UP).get(0).tint();
        assertThat(boxes.get(3 * (slabs - 1)).layers(Face.UP).get(0).candidates()).containsExactly("minecraft:blocks/stone_top");
        // the treads of the staircase carry the side texture, dimmed to a lateral patch
        assertThat(boxes.get(0).layers(Face.UP).get(0).candidates()).containsExactly("minecraft:blocks/stone_left");
        assertThat(treadColour).isNotEqualTo(topColour);
    }

    @Test
    void sphereSlicesShowTheWholeSideTextureAcrossTheirHeight() {
        List<Box> boxes = boxes(MicroblockModels.SPHERE, plain());
        // v runs from the top of the shape (0) to its bottom (1) over all the slices
        assertThat(boxes.get(boxes.size() - 3).uv(Face.SOUTH).v0()).isCloseTo(0.0, offset(EPS));
        assertThat(boxes.get(0).uv(Face.SOUTH).v1()).isCloseTo(1.0, offset(EPS));
        // the centre square shows the whole width, the bars the middle half
        assertThat(boxes.get(0).uv(Face.SOUTH).u0()).isCloseTo(0.0, offset(EPS));
        assertThat(boxes.get(0).uv(Face.SOUTH).u1()).isCloseTo(1.0, offset(EPS));
        assertThat(boxes.get(1).uv(Face.SOUTH).u0()).isCloseTo(0.25, offset(EPS));
        assertThat(boxes.get(1).uv(Face.SOUTH).u1()).isCloseTo(0.75, offset(EPS));
    }

    // ------------------------------------------------------------------ the light

    @Test
    void inventoryLightingMatchesWhatTheCapturedPicturesShow() {
        // the up, south and east faces of a block item under RenderHelper.enableGUIStandardItemLighting; the first two
        // were measured on the captured microblocks (1.0, 0.796 and 0.724 times the renderer's 1.0, 0.8 and 0.6)
        assertThat(MicroblockModels.UP_LIGHT).isCloseTo(1.32, offset(0.005));
        assertThat(MicroblockModels.SOUTH_LIGHT).isCloseTo(0.637, offset(0.005));
        assertThat(MicroblockModels.EAST_LIGHT).isCloseTo(0.435, offset(0.005));
        // the sphere's east patch is lit as the west face
        assertThat(MicroblockModels.EAST_PATCH_LIGHT).isCloseTo(0.722, offset(0.005));
    }

    @Test
    void facesAreDarkenedToTheGamesLightFromTheRenderersOwn() {
        Box post = boxes(MicroblockModels.WALL, plain()).get(0);
        // up: white stays white (the renderer already gives 1.0); south 0.637 / 0.8; east 0.435 / 0.6
        assertThat(post.layers(Face.UP).get(0).tint() & 0xFFFFFF).isIn(-1 & 0xFFFFFF, 0xFFFFFF);
        assertThat(grey(post.layers(Face.SOUTH).get(0))).isCloseTo(0.637 / 0.8 * 255, offset(1.0));
        assertThat(grey(post.layers(Face.EAST).get(0))).isCloseTo(0.435 / 0.6 * 255, offset(1.0));
    }

    @Test
    void aColouredTopIsBrightenedAndClampedLikeOpenGlDoes() {
        Layer grass = Layer.tinted(0x7CBD6B, "minecraft:blocks/grass_top");
        Host host = Host.of(IconSpec.cube(Collections.singletonList(grass), Collections.singletonList(LEFT),
            Collections.singletonList(RIGHT), 1.0), Variant.PLAIN);
        int tint = boxes(MicroblockModels.WALL, host).get(0).layers(Face.UP).get(0).tint();
        // 0x7CBD6B * 1.32, each channel at most 255: what the captured grass microblocks measure
        assertThat((double) (tint >> 16 & 0xFF)).isCloseTo(0x7C * 1.32, offset(1.0));
        assertThat((double) (tint >> 8 & 0xFF)).isCloseTo(0xBD * 1.32, offset(1.0));
        assertThat((double) (tint & 0xFF)).isCloseTo(0x6B * 1.32, offset(1.0));
        List<Layer> clamped = MicroblockModels.shade(Collections.singletonList(Layer.tinted(0xF0F0F0, "x")), 2.0);
        assertThat(clamped.get(0).tint()).isEqualTo(0xFFFFFF);
        assertThat(MicroblockModels.shade(Collections.singletonList(LEFT), 1.0)).containsExactly(LEFT);
    }

    private static double grey(Layer layer) {
        return layer.tint() & 0xFF;
    }

    // ------------------------------------------------------------------ the host

    @Test
    void hostTakesTheThreeFacesOfACubeAndOneSpriteForEverySide() {
        Host cube = Host.of(IconSpec.cube(TOP, LEFT, RIGHT), Variant.PLAIN);
        assertThat(cube.top).containsExactly(TOP);
        assertThat(cube.left).containsExactly(LEFT);
        assertThat(cube.right).containsExactly(RIGHT);
        Host sprite = Host.of(IconSpec.sprite(TOP), Variant.PLAIN);
        assertThat(sprite.top).containsExactly(TOP);
        assertThat(sprite.left).containsExactly(TOP);
        assertThat(sprite.right).containsExactly(TOP);
    }

    @Test
    void hostIsNothingForIconsWithoutFaces() {
        assertThat(Host.of(null, Variant.PLAIN)).isNull();
        assertThat(Host.of(IconSpec.none(), Variant.PLAIN)).isNull();
        assertThat(Host.of(IconSpec.model(Box.unit().all(TOP)), Variant.PLAIN)).isNull();
    }

    @Test
    void blockColourReplacesTheColourOfTheItemAndLeavesGreysAlone() {
        Layer leaves = Layer.tinted(0x48B518, "minecraft:blocks/leaves_oak");
        Layer grey = Layer.tinted(0x808080, "minecraft:blocks/stone");
        List<Layer> face = Arrays.asList(grey, leaves);
        Host host = new Host(face, face, face, Variant.PLAIN);
        Host recoloured = host.withBlockColour(0x5BAB46);
        assertThat(recoloured.top.get(0).tint()).isEqualTo(0x808080);
        assertThat(recoloured.top.get(1).tint()).isEqualTo(0x5BAB46);
        assertThat(recoloured.top.get(1).candidates()).containsExactly("minecraft:blocks/leaves_oak");
        Host none = host.withBlockColour(-1);
        assertThat(none.top.get(1).tint()).isEqualTo(-1);
        assertThat(host.coloured()).isTrue();
        assertThat(none.coloured()).isFalse();
    }

    @Test
    void recolouredPutsTheSameTintOnEveryLayer() {
        Host host = plain().recoloured(0x336699);
        assertThat(host.top.get(0).tint()).isEqualTo(0x336699);
        assertThat(host.right.get(0).tint()).isEqualTo(0x336699);
    }

    // ------------------------------------------------------------------ variants

    @Test
    void mycelium_sidesAreCutFromTheTopOfTheTexture() {
        Host host = Host.of(IconSpec.cube(TOP, LEFT, RIGHT), Variant.PINNED_SIDES);
        Box post = boxes(MicroblockModels.WALL, host).get(0);
        // a side texture starts at the top of the cuboid and is only as tall as it is, whatever height it has in the block
        assertThat(post.uv(Face.SOUTH).v0()).isCloseTo(0.0, offset(EPS));
        assertThat(post.uv(Face.SOUTH).v1()).isCloseTo(1.0, offset(EPS));
        Box arm = boxes(MicroblockModels.WALL, host).get(1);
        assertThat(arm.uv(Face.SOUTH).v0()).isCloseTo(0.0, offset(EPS));
        assertThat(arm.uv(Face.SOUTH).v1()).isCloseTo(0.8125, offset(EPS));
        assertThat(arm.uv(Face.SOUTH).u0()).isCloseTo(0.3125, offset(EPS));
        assertThat(arm.uv(Face.SOUTH).u1()).isCloseTo(0.6875, offset(EPS));
        assertThat(arm.uv(Face.EAST).u0()).isCloseTo(1 - 0.25, offset(EPS));
        assertThat(arm.uv(Face.EAST).u1()).isCloseTo(1.0, offset(EPS));
        assertThat(arm.uv(Face.UP)).isNull();
        // a plain host leaves the default crop
        assertThat(boxes(MicroblockModels.WALL, plain()).get(1).uv(Face.SOUTH)).isNull();
    }

    @Test
    void grassIsAPlainSideWithATintedFringeOnTopOfIt() {
        Layer sideBase = Layer.of("minecraft:blocks/grass_side");
        Layer fringe = Layer.tinted(0x7CBD6B, "minecraft:blocks/grass_side_overlay");
        List<Layer> side = Arrays.asList(sideBase, fringe);
        Host host = Host.of(IconSpec.cube(Collections.singletonList(Layer.tinted(0x7CBD6B, "minecraft:blocks/grass_top")),
            side, side, 1.0), Variant.GRASS);
        List<Box> boxes = boxes(MicroblockModels.FENCE, host);
        // two boxes (base and fringe) for each of the five cuboids, the fringe pinned to the top of the cuboid
        assertThat(boxes).hasSize(10);
        Box base = boxes.get(0);
        Box over = boxes.get(1);
        assertThat(base.layers(Face.SOUTH)).hasSize(1);
        assertThat(base.layers(Face.SOUTH).get(0).candidates()).containsExactly("minecraft:blocks/grass_side");
        assertThat(base.layers(Face.UP).get(0).candidates()).containsExactly("minecraft:blocks/grass_top");
        assertThat(over.layers(Face.SOUTH).get(0).candidates()).containsExactly("minecraft:blocks/grass_side_overlay");
        assertThat(over.layers(Face.UP)).isEmpty();
        assertBounds(over, 0.375, 0.0, 0.375, 0.625, 1.0, 0.625);
        assertThat(over.uv(Face.SOUTH).v0()).isCloseTo(0.0, offset(EPS));
        assertThat(over.uv(Face.SOUTH).v1()).isCloseTo(1.0, offset(EPS));
        assertThat(base.uv(Face.SOUTH)).isNull();
    }

    @Test
    void layersOfTheModelAreNotSharedWithTheHost() {
        // Box.face copies its lists, and Host is immutable
        List<Layer> top = new ArrayList<Layer>(Collections.singletonList(TOP));
        Host host = new Host(top, Collections.singletonList(LEFT), Collections.singletonList(RIGHT), Variant.PLAIN);
        top.clear();
        assertThat(host.top).hasSize(1);
    }
}
