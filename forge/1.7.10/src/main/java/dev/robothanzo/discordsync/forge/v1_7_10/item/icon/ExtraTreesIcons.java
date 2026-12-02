package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import net.minecraft.block.Block;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/** Extra Trees gives its doors an item sprite tinted by the wood encoded in their metadata. */
final class ExtraTreesIcons {
    private ExtraTreesIcons() {
    }

    static IconSpec door(Block block, int meta, List<ModTextures.Root> roots) {
        Class<?> type = block.getClass();
        if (!type.getName().equals("binnie.extratrees.block.BlockETDoor")) {
            return null;
        }
        try {
            Object door = type.getMethod("getDoorType", int.class).invoke(null, meta);
            Field id = door.getClass().getDeclaredField("id");
            id.setAccessible(true);
            String name = "extratrees:door." + id.get(door);
            Class<?> manager = Class.forName("binnie.extratrees.block.WoodManager", false, type.getClassLoader());
            Method plankType = manager.getMethod("getPlankType", int.class);
            Object plank = plankType.invoke(null, meta & 0xFF);
            int tint = (Integer) plankType.getReturnType().getMethod("getColor").invoke(plank);
            return IconSpec.sprite(IconSpec.Layer.tinted(tint,
                IconReplay.candidates("items", name, ModTextures.homes("ExtraTrees"), roots)));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
    }
}
