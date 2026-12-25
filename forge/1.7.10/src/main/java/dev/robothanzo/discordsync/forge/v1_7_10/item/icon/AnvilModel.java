package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.core.item.IconSpec.Box;
import dev.robothanzo.discordsync.core.item.IconSpec.Face;
import dev.robothanzo.discordsync.core.item.IconSpec.Layer;

import java.util.Arrays;

/**
 * The four boxes {@code RenderBlocks} draws an anvil with in an inventory: foot, ankle, waist and head. All show the
 * anvil's body texture but the head's top, which has a picture of its own for each of the three states of damage.
 */
final class AnvilModel {

    private static final Layer BODY = Layer.of("minecraft:blocks/anvil_base");

    private AnvilModel() {
    }

    static IconSpec of(int damage) {
        Layer top = Layer.of("minecraft:blocks/anvil_top_damaged_" + Math.max(0, Math.min(2, damage)));
        // The game turns the top of an anvil half around.
        Box head = Box.of(0.1875, 0.625, 0.0, 0.8125, 1.0, 1.0).all(BODY).face(Face.UP, top)
            .uv(Face.UP, 0.8125, 1.0, 0.1875, 0.0);
        return IconSpec.model(Arrays.asList(
            Box.of(0.125, 0.0, 0.125, 0.875, 0.25, 0.875).all(BODY),
            Box.of(0.25, 0.25, 0.1875, 0.75, 0.3125, 0.8125).all(BODY),
            Box.of(0.375, 0.3125, 0.25, 0.625, 0.625, 0.75).all(BODY),
            head));
    }
}
