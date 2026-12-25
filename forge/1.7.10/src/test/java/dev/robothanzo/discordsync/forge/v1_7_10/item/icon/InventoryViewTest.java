package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.core.item.IconSpec.Layer;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class InventoryViewTest {

    private static Block drawnAs(final int renderType) {
        return new Block(Material.rock) {
            @Override
            public int getRenderType() {
                return renderType;
            }
        };
    }

    @Test
    void aTurnedCubeShowsItsSouthFaceOnTheRightAndTurnsItsTop() {
        IconSpec cube = IconSpec.cube(Layer.of("a:blocks/top"), Layer.of("a:blocks/front"), Layer.of("a:blocks/side"));

        IconSpec view = InventoryView.of(cube);

        assertThat(view.faces().get(0).get(0).turns()).isEqualTo(1);
        assertThat(view.faces().get(1).get(0).texture()).isEqualTo("a:blocks/side");
        assertThat(view.faces().get(2).get(0).texture()).isEqualTo("a:blocks/front");
    }

    @Test
    void anythingButACubeStaysAsItIs() {
        IconSpec sprite = IconSpec.sprite(Layer.of("a:items/x"));

        assertThat(InventoryView.of(sprite)).isSameAs(sprite);
    }

    @Test
    void theStandardShapesAreTurnedUnlessTheModDrawsThemItself() {
        assertThat(InventoryView.turned(drawnAs(0), "minecraft:stone")).isTrue();
        assertThat(InventoryView.turned(drawnAs(31), "Forestry:logs")).isTrue();
        assertThat(InventoryView.turned(drawnAs(0), "chisel:andesite")).isFalse();
        // stairs, and a renderer of a mod's own
        assertThat(InventoryView.turned(drawnAs(10), "minecraft:oak_stairs")).isFalse();
        assertThat(InventoryView.turned(drawnAs(125), "TMechworks:RedstoneMachine")).isFalse();
    }
}
