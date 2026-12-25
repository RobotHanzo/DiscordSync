package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.core.item.IconSpec.Layer;
import dev.robothanzo.discordsync.forge.v1_7_10.item.ModNames;
import net.minecraft.block.Block;
import net.minecraft.block.BlockPumpkin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The inventory draws a block of the standard shape a quarter turn further round than it draws other shapes
 * ({@code renderBlockAsItem} turns it once more): the west side is on the left, the south side, where the front of a
 * machine is, on the right, and the top is turned with them. Block icons are put together as the block gives them
 * (top, south, east), which is what a facade or a microblock made of the block wants; this turns them into what the
 * block's own item shows. Which blocks are turned was measured against the pictures of a GTNH client.
 */
final class InventoryView {

    /** The render types {@code renderBlockAsItem} draws as a turned cube of the block's bounds. */
    private static final Set<Integer> STANDARD = new HashSet<Integer>(Arrays.asList(0, 16, 26, 31, 39));

    /** Mods that draw their standard blocks with a renderer of their own, which leaves out the turn. */
    private static final Set<String> OWN_RENDERER = new HashSet<String>(Arrays.asList("chisel", "EnderIO",
        "appliedenergistics2", "ae2fc", "OpenComputers", "gendustry"));

    private InventoryView() {
    }

    static boolean turned(Block block, String registry) {
        int type;
        try {
            type = block.getRenderType();
        } catch (RuntimeException | LinkageError e) {
            return true;
        }
        if (!STANDARD.contains(type)) {
            // the number of a mod's renderer says nothing; GregTech's renderers do turn
            return isGregTech(block.getClass());
        }
        // a jack o'lantern is drawn by the game even when the mod that adds it draws its other blocks itself
        return block instanceof BlockPumpkin || !OWN_RENDERER.contains(ModNames.namespace(registry));
    }

    private static boolean isGregTech(Class<?> block) {
        for (Class<?> type = block; type != null; type = type.getSuperclass()) {
            if (type.getName().startsWith("gregtech.")) {
                return true;
            }
            for (Class<?> implemented : type.getInterfaces()) {
                if (implemented.getName().startsWith("gregtech.")) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * The cube of a turned block: what was given as the south face is on the right, the east face (for all but a few
     * blocks the same as the west one) on the left, and the top is turned a quarter. Anything but a cube is left as is.
     */
    static IconSpec of(IconSpec icon) {
        if (icon.kind() != IconSpec.Kind.CUBE) {
            return icon;
        }
        List<Layer> top = new ArrayList<Layer>();
        for (Layer layer : icon.faces().get(0)) {
            top.add(layer.turned(1));
        }
        return IconSpec.cube(top, icon.faces().get(2), icon.faces().get(1), icon.cubeHeight());
    }
}
