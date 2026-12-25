package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.core.item.IconSpec.Layer;
import net.minecraft.block.Block;
import net.minecraft.entity.passive.EntitySheep;

import java.util.ArrayList;
import java.util.List;

/**
 * Colours the blocks whose colour by metadata only the client knows, as {@code getRenderColor} is stripped from a server:
 * ExtraUtilities' coloured blocks, which paint a greyed copy of another block's textures, and Botania's petal blocks,
 * which have the colours of wool.
 */
final class ColoredBlockIcons {

    private static final String PAINTED = "com.rwtema.extrautils.block.BlockColor";
    private static final String PETALS = "vazkii.botania.common.block.decor.BlockPetalBlock";
    private static final String ETHEREAL = "com.rwtema.extrautils.block.BlockEtherealStone";
    private static final String[] ETHEREAL_GLASS = {"etherealglass", "etherealglass1", "etherealdarkglass",
        "untherealglass1", "untherealglass", "untherealdarkglass"};
    /** GregTech's frames colour their item, but answer what borrows their texture with the bare picture. */
    private static final String FRAME = "gregtech.common.blocks.BlockFrameBox";
    /** {@code TextureColorBlockBase}'s scale. */
    private static final double GAIN = 5.0 / 3.0;

    private ColoredBlockIcons() {
    }

    /**
     * ExtraUtilities' ethereal glass, whose icon joins up with its neighbours through a class of its own that a server
     * cannot run: a block on its own is drawn from the {@code _corners} picture. {@code null} for any other block.
     */
    static IconSpec connectedGlass(Block block, int meta) {
        if (!block.getClass().getName().equals(ETHEREAL) || meta < 0 || meta >= ETHEREAL_GLASS.length) {
            return null;
        }
        Layer face = Layer.of("extrautils:blocks/ConnectedTextures/" + ETHEREAL_GLASS[meta] + "_corners");
        return IconSpec.cube(face, face, face);
    }

    /**
     * The block's faces as something that borrows its texture shows them, a facade say: in the block's colour, or
     * bare for a block whose colour only its own item has.
     */
    static IconSpec borrowed(Block block, int meta, IconSpec faces) {
        if (faces.kind() == IconSpec.Kind.CUBE) {
            for (Class<?> type = block.getClass(); type != null; type = type.getSuperclass()) {
                if (type.getName().equals(FRAME)) {
                    return paint(faces, 0xFFFFFF, 0);
                }
            }
        }
        return paint(block, meta, faces);
    }

    /** The cube in the block's colour; any other icon, and any other block, is returned as it is. */
    static IconSpec paint(Block block, int meta, IconSpec faces) {
        if (faces.kind() != IconSpec.Kind.CUBE) {
            return faces;
        }
        try {
            for (Class<?> type = block.getClass(); type != null; type = type.getSuperclass()) {
                if (type.getName().equals(PAINTED)) {
                    // the mod's own table, filled when the class is loaded
                    float[][] colours = (float[][]) type.getField("initColor").get(null);
                    return paint(faces, rgb(colours[meta & 15]), GAIN);
                }
                if (type.getName().equals(PETALS)) {
                    return paint(faces, rgb(EntitySheep.fleeceColorTable[meta & 15]), 0);
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return faces;
        }
        return faces;
    }

    /** @param gain the gain to grey the textures with first, or {@code 0} to leave them as they are */
    static IconSpec paint(IconSpec cube, int rgb, double gain) {
        return IconSpec.cube(paint(cube.faces().get(0), rgb, gain), paint(cube.faces().get(1), rgb, gain),
            paint(cube.faces().get(2), rgb, gain), cube.cubeHeight());
    }

    private static List<Layer> paint(List<Layer> layers, int rgb, double gain) {
        List<Layer> painted = new ArrayList<Layer>();
        for (Layer layer : layers) {
            Layer coloured = layer.withTint(rgb);
            painted.add(gain > 0 ? coloured.greyed(gain) : coloured);
        }
        return painted;
    }

    private static int rgb(float[] colour) {
        return (int) (colour[0] * 255) << 16 | (int) (colour[1] * 255) << 8 | (int) (colour[2] * 255);
    }
}
