package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.core.item.IconSpec.Box;
import dev.robothanzo.discordsync.core.item.IconSpec.Face;
import dev.robothanzo.discordsync.core.item.IconSpec.Layer;
import net.minecraft.block.Block;
import net.minecraft.block.BlockButton;
import net.minecraft.block.material.Material;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BlockShapesTest {

    private static final IconSpec CUBE = IconSpec.cube(Layer.of("a:blocks/top"), Layer.of("a:blocks/left"),
        Layer.of("a:blocks/right"));

    private static Block drawnAs(final int renderType) {
        return new Block(Material.rock) {
            @Override
            public int getRenderType() {
                return renderType;
            }
        };
    }

    @Test
    void aFullCubeIsLeftAsItIs() {
        assertThat(BlockShapes.apply(drawnAs(0), CUBE, true)).isSameAs(CUBE);
    }

    @Test
    void stairsAreAStepBesideAFullHalfWithTheFacesOfTheCube() {
        IconSpec stairs = BlockShapes.apply(drawnAs(10), CUBE, false);

        assertThat(stairs.kind()).isEqualTo(IconSpec.Kind.MODEL);
        assertThat(stairs.boxes()).hasSize(2);
        Box tall = stairs.boxes().get(0);
        assertThat(new double[] {tall.x0(), tall.y1(), tall.z0(), tall.z1()}).containsExactly(0, 1, 0, 0.5);
        assertThat(stairs.boxes().get(1).y1()).isEqualTo(0.5);
        assertThat(tall.layers(Face.SOUTH).get(0).candidates()).containsExactly("a:blocks/left");
        assertThat(tall.layers(Face.UP).get(0).candidates()).containsExactly("a:blocks/top");
    }

    @Test
    void fencesGatesAndWallsAreTheBoxesOfTheGame() {
        assertThat(BlockShapes.apply(drawnAs(11), CUBE, false).boxes()).hasSize(4);
        assertThat(BlockShapes.apply(drawnAs(21), CUBE, false).boxes()).hasSize(3);
        assertThat(BlockShapes.apply(drawnAs(32), CUBE, false).boxes()).hasSize(2);
    }

    @Test
    void theBoxOfATurnedBlockIsTurnedWithIt() {
        Block button = new BlockButton(false) {
        };

        Box box = BlockShapes.apply(button, CUBE, true).boxes().get(0);

        assertThat(new double[] {box.x0(), box.z0(), box.x1(), box.z1()}).containsExactly(0.375, 0.3125, 0.625, 0.6875);
    }

    @Test
    void theDragonEggIsItsTiers() {
        Box bottom = BlockShapes.apply(drawnAs(27), CUBE, false).boxes().get(7);

        assertThat(BlockShapes.apply(drawnAs(27), CUBE, false).boxes()).hasSize(8);
        assertThat(new double[] {bottom.y0(), bottom.y1(), bottom.x0()}).containsExactly(0, 0.0625, 0.3125);
    }

    @Test
    void theSidesOfACactusAreSetInFromTheBlock() {
        IconSpec cactus = BlockShapes.apply(drawnAs(13), CUBE, false);

        assertThat(cactus.boxes()).hasSize(3);
        assertThat(cactus.boxes().get(1).z1()).isEqualTo(0.9375);
        assertThat(cactus.boxes().get(1).layers(Face.SOUTH).get(0).candidates()).containsExactly("a:blocks/left");
    }

    @Test
    void aFlatPictureStaysFlat() {
        IconSpec sprite = IconSpec.sprite(Layer.of("a:items/x"));

        assertThat(BlockShapes.apply(drawnAs(11), sprite, false)).isSameAs(sprite);
    }
}
