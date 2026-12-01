package dev.robothanzo.discordsync.forge.v1_7_10.item.ghost;

import net.minecraft.util.IIcon;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Where the copies of a mod's classes keep the game's own {@code itemIcon} and {@code blockIcon}. Those fields exist
 * only on a client, so {@link Ghost} rewrites every read and write of them into a call here. Public because the
 * rewritten code lives in another class loader and calls it by name.
 */
public final class IconSlots {

    private static final Map<Object, IIcon> ITEMS = new IdentityHashMap<Object, IIcon>();
    private static final Map<Object, IIcon> BLOCKS = new IdentityHashMap<Object, IIcon>();

    /** Answers what a copy asks of the real world (another block's icon). */
    public interface Delegate {
        IIcon blockIcon(Object block, int side, int meta);
    }

    /** Reads the textures out of a mod's icon container (GregTech's {@code IIconContainer}) and makes new ones. */
    public interface Containers {
        IIcon icon(Object container, boolean overlay);

        /** A container for GregTech's factory call {@code method} ({@code textureSet} or {@code custom}). */
        Object create(String method, boolean blocks, String... arguments);
    }

    private static volatile Delegate delegate;
    private static volatile Containers containers;

    private IconSlots() {
    }

    public static void setDelegate(Delegate value) {
        delegate = value;
    }

    public static void setContainers(Containers value) {
        containers = value;
    }

    public static IIcon containerIcon(Object container) {
        Containers reader = containers;
        return container == null || reader == null ? null : reader.icon(container, false);
    }

    public static Object gtItemTextureSet(String domain, String set, String prefix) {
        return container("textureSet", false, domain, set, prefix);
    }

    public static Object gtItemTextureSetWithRegister(String domain, String set, String prefix, Object register) {
        return container("textureSet", false, domain, set, prefix);
    }

    public static Object gtBlockTextureSet(String domain, String set, String prefix) {
        return container("textureSet", true, domain, set, prefix);
    }

    public static Object gtBlockTextureSetWithRegister(String domain, String set, String prefix, Object register) {
        return container("textureSet", true, domain, set, prefix);
    }

    public static Object gtItemCustom(String domain, String name) {
        return container("custom", false, domain, name);
    }

    private static Object container(String method, boolean blocks, String... arguments) {
        Containers maker = containers;
        return maker == null ? null : maker.create(method, blocks, arguments);
    }

    /** What {@code Block.getTextureName()} gives: the name the block was built with. */
    public static String blockTextureName(Object block) {
        return field(block, net.minecraft.block.Block.class, "textureName", "field_149768_d");
    }

    /** What {@code Item.getIconString()} gives. */
    public static String itemIconString(Object item) {
        return field(item, net.minecraft.item.Item.class, "iconString", "field_111218_cA");
    }

    private static String field(Object owner, Class<?> type, String mcp, String srg) {
        try {
            Object value = cpw.mods.fml.relauncher.ReflectionHelper.findField(type, mcp, srg).get(owner);
            return value instanceof String ? (String) value : null;
        } catch (Exception | LinkageError e) {
            return null;
        }
    }

    public static IIcon containerOverlay(Object container) {
        Containers reader = containers;
        return container == null || reader == null ? null : reader.icon(container, true);
    }

    /** What {@code block.getIcon(side, meta)} gives for a block other than the copy itself. */
    public static IIcon blockIcon(Object block, int side, int meta) {
        Delegate answer = delegate;
        return answer == null ? null : answer.blockIcon(block, side, meta);
    }

    public static IIcon getItem(Object owner) {
        synchronized (ITEMS) {
            return ITEMS.get(owner);
        }
    }

    public static void putItem(Object owner, IIcon icon) {
        synchronized (ITEMS) {
            ITEMS.put(owner, icon);
        }
    }

    public static IIcon getBlock(Object owner) {
        synchronized (BLOCKS) {
            return BLOCKS.get(owner);
        }
    }

    public static void putBlock(Object owner, IIcon icon) {
        synchronized (BLOCKS) {
            BLOCKS.put(owner, icon);
        }
    }

    /** What {@code Item.registerIcons} does when a mod does not override it: register the item's own texture name. */
    public static void defaultItemRegister(Object self, Object register) {
        register(self, register, "iconString", "field_111218_cA", true);
    }

    /** What {@code Block.registerBlockIcons} does when a mod does not override it. */
    public static void defaultBlockRegister(Object self, Object register) {
        register(self, register, "textureName", "field_149768_d", false);
    }

    private static void register(Object self, Object register, String mcp, String srg, boolean item) {
        try {
            Class<?> owner = item ? net.minecraft.item.Item.class : net.minecraft.block.Block.class;
            java.lang.reflect.Field field = cpw.mods.fml.relauncher.ReflectionHelper.findField(owner, mcp, srg);
            Object name = field.get(self);
            if (!(name instanceof String)) {
                return;
            }
            java.lang.reflect.Method method = null;
            for (Class<?> type : register.getClass().getInterfaces()) {
                for (String candidate : new String[] {"func_94245_a", "registerIcon"}) {
                    try {
                        method = type.getMethod(candidate, String.class);
                    } catch (NoSuchMethodException e) {
                        // try the other name
                    }
                }
            }
            if (method != null) {
                IIcon icon = (IIcon) method.invoke(register, name);
                if (item) {
                    putItem(self, icon);
                } else {
                    putBlock(self, icon);
                }
            }
        } catch (Exception | LinkageError e) {
            // the default is only a convenience: without it the item simply has no icon
        }
    }

    /** Forgets what a copy stored (when the copy is thrown away). */
    public static void forget(Object owner) {
        synchronized (ITEMS) {
            ITEMS.remove(owner);
        }
        synchronized (BLOCKS) {
            BLOCKS.remove(owner);
        }
    }
}
