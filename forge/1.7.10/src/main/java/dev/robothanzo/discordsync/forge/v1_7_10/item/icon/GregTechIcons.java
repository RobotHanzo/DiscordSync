package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.forge.v1_7_10.item.ghost.IconRegister;
import dev.robothanzo.discordsync.forge.v1_7_10.item.ghost.IconSlots;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;

import java.lang.invoke.MethodHandle;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/**
 * GregTech's way of drawing an item (also used by GT++ and BartWorks, which build on its meta item classes).
 *
 * <p>An item below the meta item's {@code mOffset} is a generated one (a dust, a plate, a cell of some material): its
 * picture is the icon of an {@code IIconContainer} picked by the material's texture set, tinted with the material's
 * color, with a second, untinted overlay picture on top. Every other meta value has its own plain texture that the
 * item registered under {@code <unlocalized name>/<meta>}. The container's two methods are client-only, so the copy
 * of the item asks {@link IconSlots} for them, and this class reads the names straight out of the container.
 */
final class GregTechIcons {

    static {
        IconSlots.setContainers(new IconSlots.Containers() {
            @Override
            public IIcon icon(Object container, boolean overlay) {
                return GregTechIcons.container(container, overlay);
            }
        });
    }

    private GregTechIcons() {
    }

    /** Makes sure the container reader is in place before any copy asks for it. */
    static void install() {
    }

    /** The picture an {@code IIconContainer} stands for, as an icon that knows its name. */
    static IIcon container(Object container, boolean overlay) {
        try {
            String cls = container.getClass().getName();
            IconRegister.Atlas atlas = cls.contains(".blocks.") || cls.contains("BlockIcons")
                ? IconRegister.Atlas.BLOCKS : IconRegister.Atlas.ITEMS;
            String name = string(container, overlay ? new String[] {"iconOverlayName", "mOverlayName"}
                : new String[] {"iconName", "mIconName"});
            String fallback = string(container, overlay ? new String[] {"fallbackIconOverlayName"}
                : new String[] {"fallbackIconName"});
            if (name == null) {
                return null;
            }
            return IconRegister.icon(atlas, fallback == null ? name : name + "|" + fallback);
        } catch (Throwable e) {
            return null;
        }
    }

    private static String string(Object container, String[] names) {
        for (Class<?> c = container.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (String name : names) {
                try {
                    Field field = c.getDeclaredField(name);
                    field.setAccessible(true);
                    Object value = field.get(container);
                    if (value instanceof String) {
                        return (String) value;
                    }
                } catch (NoSuchFieldException | IllegalAccessException | RuntimeException e) {
                    // not here
                }
            }
        }
        return null;
    }

    /**
     * Adds the pictures of a GregTech-style item.
     *
     * @param icon    the copy's {@code getIcon(meta, pass)}
     * @param overlay the copy's {@code getOverlayIcon(meta, pass)}
     */
    static void pictures(Item item, ItemStack stack, Object copy, MethodHandle icon, MethodHandle overlay,
                         boolean multiple, MethodHandle passes, List<String> homes, List<ModTextures.Root> textures,
                         List<IconReplay.Picture> out) throws Throwable {
        int meta = stack.getItemDamage();
        Method allow = method(item, "allowMaterialRenderer", int.class);
        Method rgba = method(item, "getRGBa", ItemStack.class);
        int offset = offset(item);
        boolean generated = allow != null ? (Boolean) allow.invoke(item, meta) : meta < offset;
        if (!generated) {
            // its own texture, registered when the item registered its icons: mIconList[meta - offset][0]
            Field list = copy.getClass().getField("mIconList");
            Object[] icons = (Object[]) list.get(copy);
            int index = meta - offset;
            if (index >= 0 && index < icons.length && icons[index] instanceof IIcon[]) {
                IIcon first = ((IIcon[]) icons[index])[0];
                if (first instanceof IconRegister.Named) {
                    out.add(new IconReplay.Picture((IconRegister.Named) first, -1));
                }
            }
            return;
        }
        int count = multiple && passes != null ? (Integer) passes.invokeWithArguments(copy, meta) : 1;
        int tint = -1;
        if (rgba != null) {
            short[] color = (short[]) rgba.invoke(item, stack);
            if (color != null && color.length >= 3) {
                tint = (color[0] & 0xFF) << 16 | (color[1] & 0xFF) << 8 | (color[2] & 0xFF);
            }
        }
        for (int pass = 0; pass < Math.min(count, 4); pass++) {
            IIcon base = (IIcon) icon.invokeWithArguments(copy, meta, pass);
            IIcon over = (IIcon) overlay.invokeWithArguments(copy, meta, pass);
            if (base instanceof IconRegister.Named) {
                out.add(new IconReplay.Picture((IconRegister.Named) base, tint));
            }
            if (over instanceof IconRegister.Named) {
                out.add(new IconReplay.Picture((IconRegister.Named) over, -1));
            }
        }
    }

    private static Method method(Item item, String name, Class<?>... types) {
        try {
            return item.getClass().getMethod(name, types);
        } catch (NoSuchMethodException | LinkageError | RuntimeException e) {
            return null;
        }
    }

    private static int offset(Item item) {
        try {
            return item.getClass().getField("mOffset").getShort(item);
        } catch (Exception | LinkageError e) {
            return Integer.MAX_VALUE;
        }
    }
}
