package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.core.item.IconSpec.Layer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Tinkers' Construct tools, which are put together from parts: a handle, a head and up to two more pieces, each drawn
 * from the texture of the material it is made of. The picture is decided by the tool's own NBT ({@code RenderHandle},
 * {@code RenderHead}...: material numbers; {@code Broken}) and by texture files named
 * {@code <folder>/<material>_<tool>_<part>.png}, with the material-less {@code <folder>/_<tool>_<part>.png} for a
 * material that has no picture of its own. The client builds the same names when the game starts
 * ({@code TConstructClientRegistry.addMaterialRenderMapping}), which a server never runs.
 */
final class TinkersIcons {

    private static final String TOOL_CORE = "tconstruct.library.tools.ToolCore";
    private static final String TOOL_PART = "tconstruct.library.tools.DynamicToolPart";
    private static final int HEAD = 0;
    private static final int HEAD_BROKEN = 1;
    private static final int HANDLE = 2;
    private static final int ACCESSORY = 3;
    private static final int EXTRA = 4;

    private TinkersIcons() {
    }

    /** Whether this item is a Tinkers' tool. */
    static boolean isTool(Item item) {
        return extendsType(item, TOOL_CORE);
    }

    private static boolean extendsType(Item item, String name) {
        for (Class<?> c = item.getClass(); c != null; c = c.getSuperclass()) {
            if (c.getName().equals(name)) {
                return true;
            }
        }
        return false;
    }

    static IconSpec resolve(Item item, ItemStack stack, List<ModTextures.Root> textures) {
        if (isTool(item)) {
            return tool(item, stack, textures);
        }
        return extendsType(item, TOOL_PART) ? part(item, stack, textures) : null;
    }

    /** Crafting parts use a material-specific sprite or a material tint on the blank part. */
    private static IconSpec part(Item item, ItemStack stack, List<ModTextures.Root> textures) {
        try {
            Class<?> type = item.getClass();
            String domain = (String) type.getField("modTexPrefix").get(item);
            String folder = (String) type.getField("folder").get(item);
            String suffix = (String) type.getField("texture").get(item);
            int id = (Integer) call(item, "getMaterialID", int.class, stack);
            Class<?> customMaterial = (Class<?>) type.getField("customMaterialClass").get(item);
            Object material = material(item, id);
            String name = materialName(material);
            List<String> homes = java.util.Collections.singletonList(domain);
            if (name != null) {
                List<String> dedicated = find(textures, domain + ":" + folder + name + suffix, homes);
                if (!dedicated.isEmpty()) {
                    return IconSpec.sprite(Layer.of(dedicated.toArray(new String[0])));
                }
            }
            String[] blank = IconReplay.candidates("items", domain + ":" + folder + suffix, homes, textures);
            if (customMaterial != null) {
                ClassLoader loader = type.getClassLoader();
                Object custom = MethodHandles.lookup().findStatic(registry(loader), "getCustomMaterial",
                    MethodType.methodType(Class.forName("tconstruct.library.tools.CustomMaterial", false, loader),
                        int.class, Class.class)).invoke(id, customMaterial);
                if (custom != null) {
                    return IconSpec.sprite(Layer.tinted(custom.getClass().getField("color").getInt(custom), blank));
                }
            }
            return IconSpec.sprite(material == null ? Layer.of(blank)
                : Layer.tinted(material.getClass().getField("primaryColor").getInt(material), blank));
        } catch (Throwable e) {
            return null;
        }
    }

    /** The layers of a tool's picture from its NBT, or null when the stack has none to go by. */
    static IconSpec tool(Item item, ItemStack stack, List<ModTextures.Root> textures) {
        NBTTagCompound root = stack.getTagCompound();
        if (root == null || !root.hasKey("InfiTool", 10)) {
            return null;
        }
        try {
            NBTTagCompound tag = root.getCompoundTag("InfiTool");
            String folder = (String) call(item, "getDefaultFolder", String.class);
            String texturePath = (String) call(item, "getDefaultTexturePath", String.class);
            int colon = texturePath == null ? -1 : texturePath.indexOf(':');
            String domain = colon > 0 ? texturePath.substring(0, colon) : "tinker";
            int parts = (Integer) call(item, "getPartAmount", int.class);
            boolean broken = tag.getBoolean("Broken");

            List<Layer> layers = new ArrayList<Layer>();
            add(layers, item, textures, domain, folder, HANDLE, tag.getInteger("RenderHandle"));
            add(layers, item, textures, domain, folder, broken ? HEAD_BROKEN : HEAD, tag.getInteger("RenderHead"));
            if (parts > 2) {
                add(layers, item, textures, domain, folder, ACCESSORY, tag.getInteger("RenderAccessory"));
            }
            if (parts > 3) {
                add(layers, item, textures, domain, folder, EXTRA, tag.getInteger("RenderExtra"));
            }
            layers.removeAll(java.util.Collections.singleton(null));
            return layers.isEmpty() ? null : IconSpec.sprite(layers.toArray(new Layer[0]));
        } catch (Throwable e) {
            return null;
        }
    }

    private static void add(List<Layer> layers, Item item, List<ModTextures.Root> textures, String domain, String folder,
                            int part, int material) throws Throwable {
        String suffix = (String) call(item, "getIconSuffix", String.class, part);
        if (suffix == null || suffix.isEmpty()) {
            return;
        }
        Set<String> names = new LinkedHashSet<String>();
        String materialName = materialName(material(item, material));
        List<String> homes = java.util.Collections.singletonList(domain);
        if (materialName != null) {
            names.addAll(find(textures, domain + ":" + folder + "/" + materialName + suffix, homes));
            names.add(domain + ":items/" + folder + "/" + materialName + suffix);
        }
        names.addAll(find(textures, domain + ":" + folder + "/" + suffix, homes));
        names.add(domain + ":items/" + folder + "/" + suffix);
        layers.add(Layer.of(names.toArray(new String[0])));
    }

    private static List<String> find(List<ModTextures.Root> textures, String name, List<String> homes) {
        List<String> out = new ArrayList<String>();
        for (ModTextures.Root root : textures) {
            out.addAll(root.find("items", name, homes));
        }
        return out;
    }

    /** {@code TConstructRegistry.getMaterial(id).materialName} in the form the texture files use ("pigiron"). */
    private static Class<?> registry(ClassLoader loader) throws ClassNotFoundException {
        return Class.forName("tconstruct.library.TConstructRegistry", false, loader);
    }

    private static Object material(Item item, int id) {
        try {
            ClassLoader loader = item.getClass().getClassLoader();
            return MethodHandles.lookup().findStatic(registry(loader), "getMaterial",
                MethodType.methodType(Class.forName("tconstruct.library.tools.ToolMaterial", false, loader),
                    int.class)).invoke(id);
        } catch (Throwable e) {
            return null;
        }
    }

    private static String materialName(Object material) {
        try {
            if (material == null) {
                return null;
            }
            Object name = material.getClass().getField("materialName").get(material);
            return name == null ? null : name.toString().toLowerCase(Locale.ROOT).replace(" ", "");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
    }

    /** A public method of the tool, looked up on its own (reflection would load every type in the class). */
    private static Object call(Item item, String name, Class<?> returns, Object... args) throws Throwable {
        Class<?>[] types = new Class<?>[args.length];
        for (int i = 0; i < args.length; i++) {
            types[i] = args[i] instanceof Integer ? int.class : args[i] instanceof ItemStack ? ItemStack.class : args[i].getClass();
        }
        MethodHandle handle = MethodHandles.lookup().findVirtual(item.getClass(), name, MethodType.methodType(returns, types));
        Object[] all = new Object[args.length + 1];
        all[0] = item;
        System.arraycopy(args, 0, all, 1, args.length);
        return handle.invokeWithArguments(all);
    }
}
