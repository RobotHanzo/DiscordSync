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
 * ({@code TConstructClientRegistry.addMaterialRenderMapping}), which a server never runs. A part without a picture of its
 * own is the blank one in the material's colour, as {@code ToolCore.getColorFromItemStack} tints it.
 */
final class TinkersIcons {

    private static final String TOOL_CORE = "tconstruct.library.tools.ToolCore";
    private static final String TOOL_PART = "tconstruct.library.tools.DynamicToolPart";
    private static final String DUAL_PART = "tconstruct.library.tools.DualMaterialToolPart";
    /** The NBT names of the parts, by the render pass that draws them. */
    private static final String[] PART_NAMES = {"Handle", "Head", "Accessory", "Extra"};
    /** Tinkers' Defense's package of shields. */
    private static final String SHIELDS = "gmail.Lance5057.";
    private static final int HEAD = 0;
    private static final int HEAD_BROKEN = 1;
    private static final int HANDLE = 2;
    private static final int ACCESSORY = 3;
    private static final int EXTRA = 4;
    /** The arrows' shafts and feathers are numbered apart from the tool materials, and so are the bows' strings. */
    private static final String[] SHAFTS = {"wood", "bone", "reed", "blaze"};
    private static final String[] FLETCHINGS = {"feather", "leaf", "slime", "blueslime", "slimeleaf"};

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
        if (!extendsType(item, TOOL_PART)) {
            return null;
        }
        IconSpec part = part(item, stack, textures);
        return part != null && extendsType(item, DUAL_PART) ? secondHalf(part, item, stack, textures) : part;
    }

    /** A bolt part is two materials: the second one is drawn over the first from the {@code _2} textures. */
    private static IconSpec secondHalf(IconSpec first, Item item, ItemStack stack, List<ModTextures.Root> textures) {
        try {
            NBTTagCompound tag = stack.getTagCompound();
            if (tag == null || !tag.hasKey("DualMat", 10)) {
                return first;
            }
            Class<?> type = item.getClass();
            String domain = (String) type.getField("modTexPrefix").get(item);
            String folder = (String) type.getField("folder").get(item);
            String suffix = (String) type.getField("texture").get(item) + "_2";
            Object material = material(item, tag.getCompoundTag("DualMat").getInteger("Material2"));
            List<String> homes = java.util.Collections.singletonList(domain);
            String name = materialName(material);
            List<String> dedicated = name == null ? java.util.Collections.<String>emptyList()
                : find(textures, domain + ":" + folder + name + suffix, homes);
            String paintedName = painted(item, domain, folder, name, suffix);
            Layer second = !dedicated.isEmpty() ? Layer.of(dedicated.toArray(new String[0]))
                : paintedName != null ? Layer.of(paintedName)
                : tinted(material, IconReplay.candidates("items", domain + ":" + folder + suffix, homes, textures));
            return IconSpec.sprite(first.faces().get(0).get(0), second);
        } catch (Throwable e) {
            return first;
        }
    }

    private static Layer tinted(Object material, String[] names) throws ReflectiveOperationException {
        if (material == null) {
            return Layer.of(names);
        }
        int color = material.getClass().getField("primaryColor").getInt(material) & 0xFFFFFF;
        return color == 0xFFFFFF ? Layer.of(names) : Layer.tinted(color, names);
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
                String paintedName = painted(item, domain, folder, name, suffix);
                if (paintedName != null) {
                    return IconSpec.sprite(Layer.of(paintedName));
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
            if (tag.hasKey("RenderExtra")) {
                parts = Math.max(parts, 4); // a shield's own count of its parts is stripped from a server
            }
            boolean broken = tag.getBoolean("Broken");

            List<Layer> layers = new ArrayList<Layer>();
            add(layers, item, textures, domain, folder, HANDLE, tag, PART_NAMES[0]);
            add(layers, item, textures, domain, folder, broken ? HEAD_BROKEN : HEAD, tag, PART_NAMES[1]);
            if (parts > 2) {
                add(layers, item, textures, domain, folder, ACCESSORY, tag, PART_NAMES[2]);
            }
            if (parts > 3) {
                add(layers, item, textures, domain, folder, EXTRA, tag, PART_NAMES[3]);
            }
            layers.removeAll(java.util.Collections.singleton(null));
            if (layers.isEmpty()) {
                return null;
            }
            IconSpec icon = IconSpec.sprite(layers.toArray(new Layer[0]));
            // Arrows, bolts and throwing weapons have how much is left written on them by their renderer.
            return extendsType(item, "tconstruct.library.weaponry.AmmoItem")
                ? icon.withLabel(String.valueOf(tag.getInteger("Ammo"))) : icon;
        } catch (Throwable e) {
            return null;
        }
    }

    private static void add(List<Layer> layers, Item item, List<ModTextures.Root> textures, String domain, String folder,
                            int part, NBTTagCompound tag, String partName) throws Throwable {
        String suffix = (String) call(item, "getIconSuffix", String.class, part);
        if (suffix == null || suffix.isEmpty()) {
            return;
        }
        int id = tag.getInteger("Render" + partName);
        String[] own = ownMaterials(item, partName);
        Object material = own == null ? material(item, id) : null; // without one the part keeps its own colours
        String materialName = own == null ? materialName(material) : id >= 0 && id < own.length ? own[id] : null;
        List<String> homes = java.util.Collections.singletonList(domain);
        List<String> dedicated = materialName == null ? java.util.Collections.<String>emptyList()
            : find(textures, domain + ":" + folder + "/" + materialName + suffix, homes);
        String paintedName = dedicated.isEmpty() ? painted(item, domain, folder + "/", materialName, suffix) : null;
        if (paintedName != null) {
            dedicated = java.util.Collections.singletonList(paintedName);
        }
        Set<String> names = new LinkedHashSet<String>(dedicated);
        if (dedicated.isEmpty() || paintedName != null) {
            names.addAll(find(textures, domain + ":" + folder + "/" + suffix, homes));
            names.add(domain + ":items/" + folder + "/" + suffix);
        }
        String[] candidates = names.toArray(new String[0]);
        Layer layer;
        if (tag.hasKey(partName + "Color", 3)) {
            int color = tag.getInteger(partName + "Color") & 0xFFFFFF;
            layer = color == 0xFFFFFF ? Layer.of(candidates) : Layer.tinted(color, candidates);
        } else if (isBowstring(item, partName)) {
            int color = bowstringColour(item, id);
            layer = color == 0xFFFFFF ? Layer.of(candidates) : Layer.tinted(color, candidates);
        } else {
            layer = dedicated.isEmpty() ? tinted(material, candidates) : Layer.of(candidates);
        }
        layers.add(asRegistered(item, partName, layer));
    }

    /**
     * A shuriken is one blade drawn four times over: the client registers its picture flipped for three of the four
     * parts ({@code Shuriken.registerIcons}).
     */
    private static Layer asRegistered(Item item, String partName, Layer layer) {
        if (!extendsType(item, "tconstruct.weaponry.weapons.Shuriken")) {
            return layer;
        }
        boolean handle = partName.equals(PART_NAMES[0]);
        boolean accessory = partName.equals(PART_NAMES[2]);
        boolean extra = partName.equals(PART_NAMES[3]);
        return layer.mirrored(handle || extra, accessory || extra);
    }

    /** A bow's string: the client has no picture of it for each string, only the plain one in the string's colour. */
    private static boolean isBowstring(Item item, String partName) {
        return partName.equals(PART_NAMES[0]) && extendsType(item, "tconstruct.library.weaponry.BowBaseAmmo");
    }

    private static int bowstringColour(Item item, int id) {
        try {
            ClassLoader loader = item.getClass().getClassLoader();
            Object custom = MethodHandles.lookup().findStatic(registry(loader), "getCustomMaterial",
                MethodType.methodType(Class.forName("tconstruct.library.tools.CustomMaterial", false, loader),
                    int.class, Class.class))
                .invoke(id, Class.forName("tconstruct.library.tools.BowstringMaterial", false, loader));
            return custom == null ? 0xFFFFFF : custom.getClass().getField("color").getInt(custom) & 0xFFFFFF;
        } catch (Throwable e) {
            return 0xFFFFFF;
        }
    }

    /**
     * The names of the materials a part is made of when they are not tool materials (none for a string, which has no
     * picture of its own), or {@code null}.
     */
    private static String[] ownMaterials(Item item, String partName) {
        boolean handle = partName.equals(PART_NAMES[0]);
        boolean accessory = partName.equals(PART_NAMES[2]);
        if (isBowstring(item, partName) || accessory && extendsType(item, "tconstruct.weaponry.weapons.Crossbow")) {
            return new String[0];
        }
        if (handle && extendsType(item, "tconstruct.weaponry.ammo.ArrowAmmo")) {
            return SHAFTS;
        }
        boolean ammo = extendsType(item, "tconstruct.weaponry.ammo.ArrowAmmo")
            || extendsType(item, "tconstruct.weaponry.ammo.BoltAmmo");
        return accessory && ammo ? FLETCHINGS : null;
    }

    /** The picture of a material that a mod paints on the client (see {@link PaintedTextures}), or null. */
    private static String painted(Item item, String domain, String folder, String material, String suffix) {
        // The shields' pictures are not among those painted: the client shows such a material's plain part.
        return material != null && domain.equals("tinker") && !item.getClass().getName().startsWith(SHIELDS)
            && PaintedTextures.paints(material, item.getClass().getClassLoader())
            ? domain + ":items/" + folder + material + suffix : null;
    }

    private static List<String> find(List<ModTextures.Root> textures, String name, List<String> homes) {
        List<String> out = new ArrayList<String>();
        for (ModTextures.Root root : textures) {
            out.addAll(root.find("items", name, homes));
        }
        return out;
    }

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

    /** The registered material name in the form its texture files use, such as {@code pigiron}. */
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
