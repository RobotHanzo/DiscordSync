package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.core.item.IconSpec.Box;
import dev.robothanzo.discordsync.core.item.IconSpec.Face;
import dev.robothanzo.discordsync.core.item.IconSpec.Layer;
import dev.robothanzo.discordsync.core.item.IconSpec.Transform;
import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import java.util.Arrays;
import java.util.List;

/**
 * Draws an Applied Energistics 2 facade from the block it imitates. Its NBT names that block ({@code modid},
 * {@code itemname}) and holds its metadata in the second number of {@code x}. {@code FacadePart.renderInventory} draws a
 * panel two pixels thick with the block's south picture on every side, and behind it the cable anchor in the facade
 * item's own texture; the item renderer scales that by 1.2 across and up, which is baked into the boxes here.
 */
final class Ae2FacadeIcons {

    static final String REGISTRY = "appliedenergistics2:item.ItemFacade";
    static final String ANCHOR_TEXTURE = "appliedenergistics2:blocks/ItemFacade";

    private static final double ACROSS = 1.2;
    private static final Transform TRANSFORM = Transform.of(1.0, -0.3, -0.2, -0.4);

    private Ae2FacadeIcons() {
    }

    static boolean is(String registry) {
        return REGISTRY.equals(registry);
    }

    /** The facade's model, or {@code null} when the block it imitates or that block's picture is not known. */
    static IconSpec resolve(ItemStack stack, boolean modIcons) {
        try {
            NBTTagCompound tag = stack.getTagCompound();
            if (tag == null || !tag.hasKey("modid", 8) || !tag.hasKey("itemname", 8)) {
                return null;
            }
            String registry = tag.getString("modid") + ":" + tag.getString("itemname");
            Object block = Block.blockRegistry.getObject(registry);
            if (!(block instanceof Block) || block == Blocks.air) {
                return null;
            }
            int[] ids = tag.getIntArray("x");
            FacadeModel.Host host = BuildCraftFacadeIcons.host((Block) block, registry,
                ids.length > 1 ? ids[1] : 0, modIcons);
            return host == null ? null : of(host.south()).preferringFallback();
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    static IconSpec of(List<Layer> host) {
        Box anchor = box(7, 7, 4, 9, 9, 14, Arrays.asList(Layer.of(ANCHOR_TEXTURE)));
        return IconSpec.model(Arrays.asList(anchor, box(0, 0, 14, 16, 16, 16, host)), TRANSFORM);
    }

    /** A box given in the sixteenths of the game's renderer, showing the whole picture on the sides the view sees. */
    private static Box box(int x0, int y0, int z0, int x1, int y1, int z1, List<Layer> layers) {
        Box box = Box.of(x0 * ACROSS / 16, y0 * ACROSS / 16, z0 / 16.0, x1 * ACROSS / 16, y1 * ACROSS / 16, z1 / 16.0);
        for (Face face : new Face[] {Face.UP, Face.SOUTH, Face.EAST}) {
            box = box.face(face, layers);
        }
        // The crop of a face is that of the unscaled box, as RenderBlocks takes it from the render bounds.
        return box.uv(Face.UP, x0 / 16.0, z0 / 16.0, x1 / 16.0, z1 / 16.0)
            .uv(Face.SOUTH, x0 / 16.0, 1 - y1 / 16.0, x1 / 16.0, 1 - y0 / 16.0)
            .uv(Face.EAST, 1 - z1 / 16.0, 1 - y1 / 16.0, 1 - z0 / 16.0, 1 - y0 / 16.0);
    }
}
