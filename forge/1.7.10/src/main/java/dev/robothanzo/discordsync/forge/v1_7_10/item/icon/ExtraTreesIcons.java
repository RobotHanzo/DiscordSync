package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.core.item.IconSpec.Layer;
import dev.robothanzo.discordsync.forge.v1_7_10.item.ModNames;
import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Uses the wood species stored by Extra Trees' block items. */
final class ExtraTreesIcons {
    private static final String PACKAGE = "binnie.extratrees.block.";
    private static final List<String> HOMES = ModTextures.homes("ExtraTrees");

    private ExtraTreesIcons() {
    }

    static IconSpec block(Block block, ItemStack stack, String registry, List<ModTextures.Root> roots) {
        if (!ModNames.namespace(registry).equals("ExtraTrees")) {
            return null;
        }
        String name = ModNames.path(registry);
        int meta = stack.hasTagCompound() && stack.getTagCompound().hasKey("meta", 99)
            ? stack.getTagCompound().getInteger("meta") : stack.getItemDamage();
        ClassLoader loader = block.getClass().getClassLoader();
        try {
            switch (name) {
                case "door":
                    return door(block, meta, roots);
                case "log":
                    Object log = species(loader, "ILogType$ExtraTreeLog", meta);
                    String path = "logs/" + log.toString().toLowerCase(Locale.ROOT);
                    Layer bark = wood(path + "Bark", roots);
                    return IconSpec.cube(wood(path + "Trunk", roots), bark, bark);
                case "planks":
                case "slab":
                case "stairs":
                    Object plank = species(loader, "PlankType$ExtraTreePlanks", meta);
                    Layer layer = wood("planks/" + plank, roots);
                    List<Layer> face = Collections.singletonList(layer);
                    return IconSpec.cube(face, face, face, name.equals("slab") ? 0.5 : 1.0);
                case "gate":
                    return plankIcon(plankType(loader).invoke(null, meta), loader);
                case "fence":
                case "multifence":
                    Method description = block.getClass().getMethod("getDescription", int.class);
                    Object fence = description.invoke(block, meta);
                    return plankIcon(description.getReturnType().getMethod("getPlankType").invoke(fence), loader);
                default:
                    return null;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
    }

    private static IconSpec door(Block block, int meta, List<ModTextures.Root> roots) throws ReflectiveOperationException {
        Object door = block.getClass().getMethod("getDoorType", int.class).invoke(null, meta);
        Field id = door.getClass().getDeclaredField("id");
        id.setAccessible(true);
        String name = "extratrees:door." + id.get(door);
        Method plankType = plankType(block.getClass().getClassLoader());
        Object plank = plankType.invoke(null, meta & 0xFF);
        int tint = (Integer) plankType.getReturnType().getMethod("getColor").invoke(plank);
        return IconSpec.sprite(Layer.tinted(tint, IconReplay.candidates("items", name, HOMES, roots)));
    }

    private static Object species(ClassLoader loader, String name, int meta) throws ReflectiveOperationException {
        Class<?> type = Class.forName(PACKAGE + name, false, loader);
        Object[] variants = (Object[]) type.getField("VALUES").get(null);
        return variants[meta];
    }

    private static Method plankType(ClassLoader loader) throws ReflectiveOperationException {
        return Class.forName(PACKAGE + "WoodManager", false, loader).getMethod("getPlankType", int.class);
    }

    private static IconSpec plankIcon(Object plank, ClassLoader loader) throws ReflectiveOperationException {
        Class<?> type = Class.forName(PACKAGE + "IPlankType", false, loader);
        ItemStack source = (ItemStack) type.getMethod("getStack").invoke(plank);
        return source == null ? null : ItemIcons.resolve(source, true);
    }

    private static Layer wood(String path, List<ModTextures.Root> roots) {
        return Layer.of(IconReplay.candidates("blocks", "extratrees:" + path, HOMES, roots));
    }
}
