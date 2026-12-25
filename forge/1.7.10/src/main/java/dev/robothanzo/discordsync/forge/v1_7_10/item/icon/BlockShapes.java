package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.core.item.IconSpec.Box;
import dev.robothanzo.discordsync.core.item.IconSpec.Face;
import dev.robothanzo.discordsync.core.item.IconSpec.Layer;
import net.minecraft.block.Block;
import net.minecraft.block.BlockBasePressurePlate;
import net.minecraft.block.BlockBeacon;
import net.minecraft.block.BlockButton;
import net.minecraft.block.BlockCarpet;
import net.minecraft.block.BlockDaylightDetector;
import net.minecraft.block.BlockFenceGate;
import net.minecraft.block.BlockSlab;
import net.minecraft.block.BlockSnow;
import net.minecraft.block.BlockStairs;
import net.minecraft.block.BlockTrapDoor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The inventory shapes of blocks that are not cubes, for the game's own block classes and render types and so for the
 * mods' blocks built on them. The boxes are those of {@code RenderBlocks.renderBlockAsItem} and of the blocks'
 * {@code setBlockBoundsForItemRender}.
 */
final class BlockShapes {

    private static final int STAIRS = 10;
    private static final int FENCE = 11;
    private static final int FENCE_GATE = 21;
    private static final String MALISIS_DOORS = "net.malisis.doors.";
    private static final int CACTUS = 13;
    private static final int DRAGON_EGG = 27;
    /** The thickness given to a face that the game draws on its own, away from the sides of its box. */
    private static final double SHEET = 1.0 / 256;
    /** The radius and the height of each tier of the dragon egg, from the top, in sixteenths. */
    private static final int[][] EGG = {{2, 1}, {3, 1}, {4, 1}, {5, 2}, {6, 3}, {7, 5}, {6, 2}, {3, 1}};
    private static final int WALL = 32;

    private BlockShapes() {
    }

    /**
     * The cube icon of a block in the block's shape; anything else, and a full cube, comes back as it is.
     *
     * @param turned whether the icon is that of a block the inventory turns a quarter ({@link InventoryView})
     */
    static IconSpec apply(Block block, IconSpec icon, boolean turned) {
        if (icon.kind() != IconSpec.Kind.CUBE) {
            return icon;
        }
        if (block instanceof BlockBeacon) {
            return beacon(icon.faces().get(1));
        }
        if (block.getRenderType() == CACTUS) {
            return cactus(icon.faces());
        }
        double[][] boxes = boxes(block);
        if (boxes == null) {
            return icon;
        }
        List<Box> model = new ArrayList<Box>();
        for (double[] box : boxes) {
            // a turned block's point (x, z) is at (z, 1 - x) in the view
            model.add(box(turned ? new double[] {box[2], box[1], 1 - box[3], box[5], box[4], 1 - box[0]} : box,
                icon.faces()));
        }
        return IconSpec.model(model);
    }

    /** {@code x0, y0, z0, x1, y1, z1} of each box of the block, or {@code null} for a cube. */
    static double[][] boxes(Block block) {
        int type = block.getRenderType();
        boolean malisis = block.getClass().getName().startsWith(MALISIS_DOORS);
        // a mod's stairs may have a renderer of their own, with its own number
        if (type == STAIRS || block instanceof BlockStairs) {
            return new double[][] {{0, 0, 0, 1, 1, 0.5}, {0, 0, 0.5, 1, 0.5, 1}};
        }
        // a mod's gates may be drawn by a renderer of its own
        if (block instanceof BlockFenceGate && malisis) {
            // MalisisDoors draws the closed gate as it stands in the world
            return new double[][] {{0.4375, 0.3125, 0, 0.5625, 1, 0.125}, {0.4375, 0.3125, 0.875, 0.5625, 1, 1},
                {0.4375, 0.375, 0.375, 0.5625, 0.9375, 0.625},
                {0.4375, 0.375, 0.125, 0.5625, 0.5625, 0.375}, {0.4375, 0.375, 0.625, 0.5625, 0.5625, 0.875},
                {0.4375, 0.75, 0.125, 0.5625, 0.9375, 0.375}, {0.4375, 0.75, 0.625, 0.5625, 0.9375, 0.875}};
        }
        if (type == FENCE_GATE || block instanceof BlockFenceGate) {
            return new double[][] {{0.4375, 0.3, 0, 0.5625, 1, 0.125}, {0.4375, 0.3, 0.875, 0.5625, 1, 1},
                {0.4375, 0.5, 0, 0.5625, 0.9375, 1}};
        }
        if (type == DRAGON_EGG) {
            return dragonEgg();
        }
        switch (type) {
            case FENCE:
                return new double[][] {{0.375, 0, 0, 0.625, 1, 0.25}, {0.375, 0, 0.75, 0.625, 1, 1},
                    {0.4375, 0.8125, -0.125, 0.5625, 0.9375, 1.125}, {0.4375, 0.3125, -0.125, 0.5625, 0.4375, 1.125}};
            case WALL:
                return new double[][] {{0, 0, 0.3125, 1, 0.8125, 0.6875}, {0.25, 0, 0.25, 0.75, 1, 0.75}};
            default:
                break;
        }
        if (block instanceof BlockSlab) {
            return block.isOpaqueCube() ? null : new double[][] {{0, 0, 0, 1, 0.5, 1}};
        }
        if (block instanceof BlockBasePressurePlate) {
            return new double[][] {{0, 0.375, 0, 1, 0.625, 1}};
        }
        if (block instanceof BlockTrapDoor) {
            if (malisis) {
                return new double[][] {{0, 0.5, 0, 1, 0.6875, 1}};
            }
            return new double[][] {{0, 0.40625, 0, 1, 0.59375, 1}};
        }
        if (block instanceof BlockButton) {
            return new double[][] {{0.3125, 0.375, 0.375, 0.6875, 0.625, 0.625}};
        }
        if (block instanceof BlockCarpet) {
            return new double[][] {{0, 0, 0, 1, 0.0625, 1}};
        }
        if (block instanceof BlockDaylightDetector) {
            return new double[][] {{0, 0, 0, 1, 0.375, 1}};
        }
        return block instanceof BlockSnow ? new double[][] {{0, 0, 0, 1, 0.125, 1}} : null;
    }

    private static double[][] dragonEgg() {
        double[][] tiers = new double[EGG.length][];
        int below = 0;
        for (int i = 0; i < EGG.length; i++) {
            double radius = EGG[i][0] / 16.0;
            double top = 1 - below / 16.0;
            below += EGG[i][1];
            tiers[i] = new double[] {0.5 - radius, 1 - below / 16.0, 0.5 - radius, 0.5 + radius, top, 0.5 + radius};
        }
        return tiers;
    }

    /** A cactus: each side is a full face set a sixteenth into the block, so the faces cross at the corners. */
    private static IconSpec cactus(List<List<Layer>> faces) {
        return IconSpec.model(Box.of(0, 1 - SHEET, 0, 1, 1, 1).face(Face.UP, faces.get(0)),
            Box.of(0, 0, 0.9375 - SHEET, 1, 1, 0.9375).face(Face.SOUTH, faces.get(1)),
            Box.of(0.9375 - SHEET, 0, 0, 0.9375, 1, 1).face(Face.EAST, faces.get(2)));
    }

    /** A beacon: a core on a slab of obsidian inside a shell of glass, all of it seen through the glass. */
    private static IconSpec beacon(List<Layer> core) {
        List<Layer> glass = Collections.singletonList(Layer.of("minecraft:blocks/glass"));
        return IconSpec.model(cube(Box.of(0.125, 0, 0.125, 0.875, 0.1875, 0.875), "minecraft:blocks/obsidian"),
            Box.of(0.1875, 0.1875, 0.1875, 0.8125, 0.875, 0.8125).all(core),
            // only the near sides: the game does not draw the far ones
            Box.unit().topLeftRight(glass, glass, glass));
    }

    private static Box cube(Box box, String texture) {
        return box.all(Layer.of(texture));
    }

    private static Box box(double[] b, List<List<Layer>> faces) {
        return Box.of(b[0], b[1], b[2], b[3], b[4], b[5])
            .face(Face.UP, faces.get(0))
            .face(Face.SOUTH, faces.get(1))
            .face(Face.EAST, faces.get(2));
    }
}
