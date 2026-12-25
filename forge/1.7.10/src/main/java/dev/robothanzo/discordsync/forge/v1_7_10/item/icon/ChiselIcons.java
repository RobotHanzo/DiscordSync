package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.core.item.IconSpec.Layer;
import dev.robothanzo.discordsync.forge.v1_7_10.item.ModNames;
import net.minecraft.block.Block;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Draws Chisel's blocks. A server keeps no texture names for them, so they are read once from the code that registers
 * them ({@link ChiselRegistrations}); which of a name's pictures a face shows depends, as in Chisel's
 * {@code TextureType}, on which files exist: {@code -top} and {@code -side}, a connected texture ({@code -ctm*}) or a
 * sheet of variants ({@code -v*}, {@code -r*}), of which the inventory shows one tile.
 */
final class ChiselIcons {

    private static final String FEATURE = "team.chisel.Features$";
    /** More than Chisel has features; the numbering of anonymous classes has no long gaps. */
    private static final int FEATURES = 400;
    private static final int GAP = 16;

    private static final Map<ClassLoader, Map<String, Map<Integer, ChiselRegistrations.Variation>>> CACHE =
        new ConcurrentHashMap<ClassLoader, Map<String, Map<Integer, ChiselRegistrations.Variation>>>();

    private ChiselIcons() {
    }

    static boolean is(String registry) {
        return ModNames.namespace(registry).equals("chisel");
    }

    /**
     * The item's own picture of a block, given the one worked out so far. Only Chisel's renderer of the item draws the
     * texture that shows through a variation's holes: a facade or microblock cut from the block has the holes. The
     * colour under a glowing block is as bright on every side.
     */
    static IconSpec item(Block block, String registry, int meta, IconSpec picture, List<ModTextures.Root> textures) {
        ChiselRegistrations.Variation variation = is(registry) ? variation(block, registry, meta) : null;
        if (variation == null || variation.under == null) {
            return picture;
        }
        try {
            IconSpec layered = over(picture, variation.under,
                variation.glows ? glow(block.getClass().getClassLoader(), meta) : -1, textures);
            return variation.glows ? glowing(layered) : layered;
        } catch (RuntimeException | LinkageError e) {
            return picture;
        }
    }

    /** The block's cube at this metadata, or {@code null} when it is not one of the variations Chisel registers. */
    static IconSpec block(Block block, String registry, int meta, List<ModTextures.Root> textures) {
        if (!is(registry)) {
            return null;
        }
        if (ModNames.path(registry).equals("present")) {
            // its item renderer leaves out the step that centres a block, which shows it a little higher
            return IconSpec.model(ChestModel.frontRight("chisel:blocks/present/presentChest" + (meta & 15)))
                .withTransform(IconSpec.Transform.of(1, 0, 0, 0));
        }
        try {
            ChiselRegistrations.Variation variation = variation(block, registry, meta);
            if (variation == null) {
                return null;
            }
            IconSpec cube = variation.texture == null ? vanilla(variation.block, variation.blockMeta)
                : variation.quarter ? quarter(variation.domain, variation.texture, textures)
                : cube(variation.domain, variation.texture, textures);
            return cube == null ? null : shaped(block.getClass().getSimpleName(), cube);
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    private static ChiselRegistrations.Variation variation(Block block, String registry, int meta) {
        try {
            Map<Integer, ChiselRegistrations.Variation> variations =
                registrations(block.getClass().getClassLoader()).get(ModNames.path(registry));
            return variations == null ? null : variations.get(meta);
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    /**
     * The cube or sprite drawn over a texture that shows through its holes: the mod's, or the game's water or lava.
     * Anything else is returned as it is.
     */
    static IconSpec over(IconSpec picture, String under, int tint, List<ModTextures.Root> textures) {
        if (picture.kind() != IconSpec.Kind.CUBE && picture.kind() != IconSpec.Kind.SPRITE) {
            return picture;
        }
        String found = find(textures, "chisel:" + under);
        String name = found != null ? found : "minecraft:blocks/" + under;
        Layer below = tint < 0 ? Layer.of(name) : Layer.tinted(tint, name);
        List<List<Layer>> faces = new ArrayList<List<Layer>>();
        for (List<Layer> face : picture.faces()) {
            List<Layer> layers = new ArrayList<Layer>();
            layers.add(below);
            layers.addAll(face);
            faces.add(layers);
        }
        return picture.kind() == IconSpec.Kind.SPRITE ? IconSpec.sprite(faces.get(0).toArray(new Layer[0]))
            : IconSpec.cube(faces.get(0), faces.get(1), faces.get(2), picture.cubeHeight());
    }

    /**
     * A full cube of {@link #over} with its bottom layer taken out of the faces and put on an unlit sheet just behind
     * each of them. Anything else is returned as it is.
     */
    static IconSpec glowing(IconSpec cube) {
        if (cube.kind() != IconSpec.Kind.CUBE || cube.cubeHeight() < 1) {
            return cube;
        }
        List<Layer> under = cube.faces().get(0).subList(0, 1);
        List<List<Layer>> over = new ArrayList<List<Layer>>();
        for (List<Layer> face : cube.faces()) {
            over.add(face.subList(1, face.size()));
        }
        double in = 1 - 1.0 / 512;
        return IconSpec.model(IconSpec.Box.unit().topLeftRight(over.get(0), over.get(1), over.get(2)))
            .withQuads(Arrays.asList(
                IconSpec.Quad.of(null, under, new double[] {0, in, 0, 0, 0}, new double[] {0, in, 1, 0, 1},
                    new double[] {1, in, 1, 1, 1}, new double[] {1, in, 0, 1, 0}),
                IconSpec.Quad.of(null, under, new double[] {0, 1, in, 0, 0}, new double[] {0, 0, in, 0, 1},
                    new double[] {1, 0, in, 1, 1}, new double[] {1, 1, in, 1, 0}),
                IconSpec.Quad.of(null, under, new double[] {in, 1, 1, 0, 0}, new double[] {in, 0, 1, 0, 1},
                    new double[] {in, 0, 0, 1, 1}, new double[] {in, 1, 0, 1, 0})));
    }

    /** The colour the configuration gives a glowing block's metadata, or {@code -1} when it cannot be read. */
    private static int glow(ClassLoader loader, int meta) {
        try {
            int[] colours = (int[]) Class.forName("team.chisel.config.Configurations", true, loader)
                .getField("configColors").get(null);
            return colours[meta & 15] & 0xFFFFFF;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return -1;
        }
    }

    /** The cube of one texture name, or {@code null} when the mod has no file of it. */
    static IconSpec cube(String domain, String texture, List<ModTextures.Root> textures) {
        if (domain.equals("minecraft")) {
            return all(Layer.of("minecraft:blocks/" + texture)); // the game's files are not among the mod's
        }
        String name = domain + ":" + texture;
        String top = find(textures, name + "-top");
        String side = find(textures, name + "-side");
        if (top != null && side != null) {
            return cube(Layer.of(top), Layer.of(side));
        }
        for (String connected : new String[] {"-ctmv", "-ctmh"}) {
            String sheet = find(textures, name + connected);
            if (sheet != null && top != null) {
                return cube(Layer.of(top), Layer.tile(2, 2, 0, sheet));
            }
        }
        String sheet = find(textures, name + "-v9");
        if (sheet != null) {
            return all(Layer.tile(3, 3, 4, sheet));
        }
        sheet = find(textures, name + "-v4");
        if (sheet != null) {
            return all(Layer.tile(2, 2, 0, sheet));
        }
        String plain = find(textures, name);
        if (plain != null && find(textures, name + "-ctm") != null) {
            return all(Layer.of(plain));
        }
        sheet = find(textures, name + "-r16");
        if (sheet != null) {
            return all(Layer.tile(4, 4, 5, sheet));
        }
        sheet = find(textures, name + "-r9");
        if (sheet != null) {
            return all(Layer.tile(3, 3, 4, sheet));
        }
        sheet = find(textures, name + "-r4");
        if (sheet != null) {
            return all(Layer.tile(2, 2, 0, sheet));
        }
        return plain == null ? null : all(Layer.of(plain));
    }

    /** The cube of the top left quarter of a texture, or {@code null} when the mod has no file of it. */
    private static IconSpec quarter(String domain, String texture, List<ModTextures.Root> textures) {
        String sheet = find(textures, domain + ":" + texture);
        return sheet == null ? null : all(Layer.tile(2, 2, 0, sheet));
    }

    /** A variation that keeps the look of one of the game's blocks. */
    private static IconSpec vanilla(Object block, int meta) {
        Object name = Block.blockRegistry.getNameForObject(block);
        if (name == null || !ModNames.namespace(name.toString()).equals("minecraft")) {
            return null;
        }
        String path = ModNames.path(name.toString());
        IconSpec known = ItemIcons.vanillaBlock(path, meta);
        if (known != null) {
            return known;
        }
        Layer plain = Layer.of("minecraft:blocks/" + path);
        return all(plain);
    }

    /** Chisel's carpets, slabs, panes and torches share their names with the block they are a thinner kind of. */
    static IconSpec shaped(String type, IconSpec cube) {
        if (cube.kind() != IconSpec.Kind.CUBE) {
            return cube;
        }
        List<Layer> top = cube.faces().get(0);
        List<Layer> left = cube.faces().get(1);
        List<Layer> right = cube.faces().get(2);
        if (type.contains("Pane") || type.contains("Torch")) {
            return IconSpec.sprite(left.toArray(new Layer[0]));
        }
        if (type.contains("Carpet")) {
            return IconSpec.cube(top, left, right, 1.0 / 16);
        }
        return type.contains("Slab") ? IconSpec.cube(top, left, right, 0.5) : cube;
    }

    private static IconSpec cube(Layer top, Layer side) {
        return IconSpec.cube(top, side, side);
    }

    private static IconSpec all(Layer layer) {
        return IconSpec.cube(layer, layer, layer);
    }

    private static String find(List<ModTextures.Root> textures, String name) {
        for (ModTextures.Root root : textures) {
            List<String> found = root.find("blocks", name, Collections.<String>emptyList());
            if (!found.isEmpty()) {
                return found.get(0);
            }
        }
        return null;
    }

    private static Map<String, Map<Integer, ChiselRegistrations.Variation>> registrations(ClassLoader loader) {
        Map<String, Map<Integer, ChiselRegistrations.Variation>> known = CACHE.get(loader);
        if (known == null) {
            known = ChiselRegistrations.read(features(loader), loader);
            CACHE.put(loader, known);
        }
        return known;
    }

    private static List<byte[]> features(ClassLoader loader) {
        List<byte[]> classes = new ArrayList<byte[]>();
        int missing = 0;
        for (int i = 1; i <= FEATURES && missing < GAP; i++) {
            String resource = (FEATURE + i).replace('.', '/') + ".class";
            try (InputStream in = loader.getResourceAsStream(resource)) {
                if (in == null) {
                    missing++;
                    continue;
                }
                missing = 0;
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) {
                    bytes.write(buffer, 0, read);
                }
                classes.add(bytes.toByteArray());
            } catch (IOException e) {
                missing++;
            }
        }
        return classes;
    }
}
