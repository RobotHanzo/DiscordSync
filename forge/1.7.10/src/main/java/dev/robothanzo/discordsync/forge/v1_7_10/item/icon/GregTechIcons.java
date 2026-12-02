package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.forge.v1_7_10.item.ghost.IconRegister;
import dev.robothanzo.discordsync.forge.v1_7_10.item.ghost.IconSlots;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;

import java.lang.invoke.MethodHandle;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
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

            @Override
            public Object create(String method, boolean blocks, String... arguments) {
                return GregTechIcons.make(method, blocks, arguments);
            }
        });
    }

    private GregTechIcons() {
    }

    /** Makes sure the container reader is in place before any copy asks for it. */
    static void install() {
    }

    /** What a container made by {@link #make} remembers: the texture names it stands for. */
    private static final class Names implements java.lang.reflect.InvocationHandler {
        final String name;
        final String overlay;
        final String fallback;
        final String fallbackOverlay;
        final boolean blocks;

        Names(String name, String fallback, boolean blocks) {
            this.name = name;
            this.overlay = name + "_OVERLAY";
            this.fallback = fallback;
            this.fallbackOverlay = fallback == null ? null : fallback + "_OVERLAY";
            this.blocks = blocks;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            if (method.getName().equals("toString")) {
                return "IIconContainer[" + name + "]";
            }
            if (method.getName().equals("hashCode")) {
                return System.identityHashCode(proxy);
            }
            if (method.getName().equals("equals")) {
                return proxy == args[0];
            }
            Class<?> type = method.getReturnType();
            return type == boolean.class ? (Object) Boolean.FALSE : type == int.class ? (Object) Integer.valueOf(0) : null;
        }
    }

    /**
     * An {@code IIconContainer} for one of GregTech's factory calls: a texture set picture ({@code domain}, set name,
     * file prefix), with the "no set" picture as its fallback, or a custom one. It answers nothing itself; the names
     * are read back by {@link #container}.
     */
    static Object make(String method, boolean blocks, String[] arguments) {
        try {
            String name;
            String fallback = null;
            if (method.equals("textureSet")) {
                name = arguments[0] + ":materialicons/" + arguments[1] + arguments[2];
                fallback = arguments[0] + ":materialicons/NONE" + arguments[2];
            } else {
                name = arguments[0] + ":" + arguments[1];
            }
            Class<?> type = Class.forName("gregtech.api.interfaces.IIconContainer", false, GregTechIcons.class.getClassLoader());
            return java.lang.reflect.Proxy.newProxyInstance(GregTechIcons.class.getClassLoader(), new Class<?>[] {type},
                new Names(name, fallback, blocks));
        } catch (Throwable e) {
            return null;
        }
    }

    /** The picture an {@code IIconContainer} stands for, as an icon that knows its name. */
    static IIcon container(Object container, boolean overlay) {
        if (container == null) {
            return null;
        }
        try {
            if (java.lang.reflect.Proxy.isProxyClass(container.getClass())
                && java.lang.reflect.Proxy.getInvocationHandler(container) instanceof Names) {
                Names names = (Names) java.lang.reflect.Proxy.getInvocationHandler(container);
                String main = overlay ? names.overlay : names.name;
                String second = overlay ? names.fallbackOverlay : names.fallback;
                return IconRegister.icon(names.blocks ? IconRegister.Atlas.BLOCKS : IconRegister.Atlas.ITEMS,
                    second == null ? main : main + "|" + second);
            }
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
        for (String name : names) {
            Object value = field(container, name);
            if (value instanceof String) {
                return (String) value;
            }
        }
        return null;
    }

    static Object field(Object object, String name) {
        for (Class<?> type = object.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(object);
            } catch (NoSuchFieldException e) {
                // Look in the superclass.
            } catch (IllegalAccessException | RuntimeException | LinkageError e) {
                return null;
            }
        }
        return null;
    }

    /** GregTech's inventory renderer layers the handle and head, each with its own material tint and overlay. */
    static IconSpec tool(Item item, ItemStack stack, List<ModTextures.Root> textures) {
        Method statsMethod = method(item, "getToolStats", ItemStack.class);
        if (statsMethod == null || !statsMethod.getReturnType().getName().equals("gregtech.api.interfaces.IToolStats")) {
            return null;
        }
        try {
            Object stats = statsMethod.invoke(item, stack);
            if (stats == null) {
                return null;
            }
            Class<?> type = statsMethod.getReturnType();
            Method icon = type.getMethod("getIcon", boolean.class, ItemStack.class);
            Method color = type.getMethod("getRGBa", boolean.class, ItemStack.class);
            List<IconSpec.Layer> layers = new ArrayList<IconSpec.Layer>();
            toolPart(layers, icon, color, stats, stack, false, textures);
            toolPart(layers, icon, color, stats, stack, true, textures);
            return layers.isEmpty() ? null : IconSpec.sprite(layers.toArray(new IconSpec.Layer[0]));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
    }

    private static void toolPart(List<IconSpec.Layer> layers, Method icon, Method color, Object stats,
                                 ItemStack stack, boolean head, List<ModTextures.Root> textures)
        throws ReflectiveOperationException {
        Object part = icon.invoke(stats, head, stack);
        IIcon base = container(part, false);
        IIcon overlay = container(part, true);
        List<String> homes = ModTextures.homes("gregtech");
        if (base instanceof IconRegister.Named) {
            layers.add(IconReplay.layer(new IconReplay.Picture((IconRegister.Named) base,
                tint((short[]) color.invoke(stats, head, stack))), homes, textures));
        }
        if (overlay instanceof IconRegister.Named) {
            layers.add(IconReplay.layer(new IconReplay.Picture((IconRegister.Named) overlay, -1), homes, textures));
        }
    }

    static int tint(short[] color) {
        return color == null || color.length < 3 ? -1
            : (color[0] & 0xFF) << 16 | (color[1] & 0xFF) << 8 | (color[2] & 0xFF);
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
        int tint = rgba == null ? -1 : tint((short[]) rgba.invoke(item, stack));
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
