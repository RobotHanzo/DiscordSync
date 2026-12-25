package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.core.item.IconSpec.Layer;
import dev.robothanzo.discordsync.forge.v1_7_10.item.ModNames;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Draws a BuildCraft facade ({@code BuildCraft|Transport:pipeFacade}) from what it is made of, instead of from a picture
 * of it. A facade's NBT names the block it imitates (the <i>host</i>) and whether it is the hollow kind; the inventory
 * picture is that block's textures on a thin panel, which {@link FacadeModel} describes as boxes. There is one
 * facade item for every host block and metadata the pack knows (some 16,000 pictures), so drawing them saves the pack
 * all of those.
 *
 * <p>What the host shows on the sides the inventory view sees comes from the same machinery as any block icon: the
 * block's own {@code getIcon(side, meta)} replayed for a mod block (which is what BuildCraft itself asks), the vanilla
 * tables and the naming guesses otherwise. A host whose pictures cannot be worked out has no facade picture here
 * ({@code null}), and the captured sprite of the pack, if there is one, is what the caller falls back to.
 */
final class BuildCraftFacadeIcons {

    static final String REGISTRY = "BuildCraft|Transport:pipeFacade";

    /** {@code FacadeType.Phased} is the second of BuildCraft's two facade types. */
    private static final int TYPE_PHASED = 1;
    private static final int TAG_COMPOUND = 10;
    /** GregTech's old ore block ({@code gt.blockores}) answers every {@code getIcon} with a plain stone texture. */
    private static final String LEGACY_ORE = "gregtech.common.blocks.BlockOresAbstractLegacy";
    /**
     * The blocks of GregTech's ores ({@code gt.blockores2..7}) and BartWorks' ({@code bw.blockores.01..04}). Their
     * {@code getIcon(side, meta)} is the stone type the ore sits in: the ore itself is only in their {@code getTextures},
     * on top of that stone, which is what their item shows and what a facade does not.
     */
    private static final String[] STONE_BASED_ORES = {"gregtech.common.blocks.GTBlockOre",
        "bartworks.system.material.BWMetaGeneratedOres"};

    private BuildCraftFacadeIcons() {
    }

    /** How a host's pictures are got from its class, which a mod's own name decides (the mods are not on our path). */
    enum Origin {
        /** What a block shows in the inventory and in a facade is the same: ask the block, or guess from its names. */
        ITEM_LOOK,
        /** {@link #LEGACY_ORE}: plain stone, whatever side and metadata. */
        LEGACY_STONE,
        /** {@link #STONE_BASED_ORES}: the stone of the ore, without the ore. */
        STONE_BASE
    }

    /** The origin of a host's pictures, from its class and the names of its superclasses. */
    static Origin origin(Class<?> type) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            String name = current.getName();
            if (name.equals(LEGACY_ORE)) {
                return Origin.LEGACY_STONE;
            }
            for (String ore : STONE_BASED_ORES) {
                if (name.equals(ore)) {
                    return Origin.STONE_BASE;
                }
            }
        }
        return Origin.ITEM_LOOK;
    }

    static boolean is(String registry) {
        return REGISTRY.equals(registry);
    }

    /** One state of a facade: the host block and metadata it shows, and how. */
    static final class State {
        /** The host's registry name, or {@code null} when the tag names none. */
        final String block;
        /** BuildCraft reads the metadata as a signed byte; so does this. */
        final int meta;
        final boolean hollow;
        /** Whether a wire is attached: the second state of a phased facade has one. */
        final boolean wired;

        State(String block, int meta, boolean hollow, boolean wired) {
            this.block = block;
            this.meta = meta;
            this.hollow = hollow;
            this.wired = wired;
        }
    }

    // ------------------------------------------------------------------ the item's NBT

    /**
     * The state of the facade that its inventory picture shows, or {@code null} when it has none. A basic facade shows its
     * first state; a phased one cycles through its states in the game, of which this takes the one without a wire (the
     * facade's own block rather than the one that is only there while the wire is on), or the first.
     */
    static State state(NBTTagCompound tag) {
        if (tag == null) {
            return null;
        }
        List<State> states = new ArrayList<State>();
        if (tag.hasKey("name")) {
            // The shape of the very first versions, which BuildCraft converts when it reads the item.
            states.add(new State(tag.getString("name"), tag.getInteger("meta"), false, false));
        } else if (tag.hasKey("states")) {
            NBTTagList list = tag.getTagList("states", TAG_COMPOUND);
            for (int i = 0; i < list.tagCount(); i++) {
                NBTTagCompound entry = list.getCompoundTagAt(i);
                states.add(new State(entry.hasKey("block") ? entry.getString("block") : null,
                    entry.getByte("metadata"), entry.hasKey("hollow") && entry.getBoolean("hollow"), entry.hasKey("wire")));
            }
        }
        if (states.isEmpty()) {
            return null;
        }
        if (tag.hasKey("type") && tag.getInteger("type") == TYPE_PHASED) {
            for (State state : states) {
                if (!state.wired) {
                    return state;
                }
            }
        }
        return states.get(0);
    }

    // ------------------------------------------------------------------ the picture

    /**
     * The facade's model, or {@code null} when it cannot be drawn from what is known (no host block, an unknown block,
     * a host without a picture): the caller then keeps whatever it would have used.
     */
    static IconSpec resolve(ItemStack stack, boolean modIcons) {
        try {
            State state = state(stack.getTagCompound());
            if (state == null || state.block == null) {
                return null;
            }
            Object found = Block.blockRegistry.getObject(state.block);
            if (!(found instanceof Block) || found == Blocks.air) {
                return null; // the registry hands out air for a name it does not know
            }
            return model((Block) found, state, modIcons);
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    /** The facade of {@code state} on the host {@code block}; separate from {@link #resolve} so it needs no registry. */
    static IconSpec model(Block block, State state, boolean modIcons) {
        Object name = Block.blockRegistry.getNameForObject(block);
        String registry = name != null ? name.toString() : state.block;
        FacadeModel.Host host = host(block, registry, state.meta, modIcons);
        if (host == null) {
            return null;
        }
        // Like the original, a solid facade is given the structure pipe's stub when the material is opaque.
        return FacadeModel.of(host, state.hollow, opaque(block)).preferringFallback();
    }

    /** What the real renderer tests before it adds the stub: a missing material counts as opaque. */
    static boolean opaque(Block block) {
        try {
            Material material = block.getMaterial();
            return material == null || material.isOpaque();
        } catch (RuntimeException | LinkageError e) {
            return true;
        }
    }

    /** What the host block shows on the three sides an inventory icon can see, or {@code null} when that is not known. */
    static FacadeModel.Host host(Block block, String registry, int meta, boolean modIcons) {
        String namespace = ModNames.namespace(registry);
        boolean vanilla = namespace.equals("minecraft");
        IconSpec spec = vanilla ? ItemIcons.vanillaBlock(ModNames.path(registry), meta) : null;
        Origin origin = vanilla ? Origin.ITEM_LOOK : origin(block.getClass());
        if (origin == Origin.LEGACY_STONE) {
            Layer stone = Layer.of("minecraft:blocks/stone");
            return host(IconSpec.cube(stone, stone, stone));
        }
        List<ModTextures.Root> textures = vanilla ? Collections.<ModTextures.Root>emptyList()
            : ItemIcons.textures(block.getClass(), registry);
        if (origin == Origin.STONE_BASE) {
            // Never the item's look (stone plus ore): without the means to read the stone there is no picture here.
            // The stone index of these blocks is 0 for every value below 1000 and for every negative one, so a byte's
            // metadata does not change it; the block's texture cache is asked for a non-negative one only.
            return modIcons ? host(GregTechBlockIcons.base(block, Math.max(0, meta), textures)) : null;
        }
        if (spec == null && !vanilla && modIcons) {
            spec = ChiselIcons.block(block, registry, meta, textures);
        }
        if (spec == null && !vanilla && modIcons) {
            spec = RailcraftIcons.sheet(registry, meta, textures);
        }
        if (spec == null && !vanilla && modIcons) {
            // What BuildCraft asks the block is getIcon(side, meta) and getRenderColor(meta), which is what a replay gives;
            // the item's own look (a machine's front, an ore's overlay) is not what the facade shows.
            spec = IconReplay.block(block, meta, true, ModTextures.homes(namespace), textures);
        }
        if (spec == null || spec.kind() == IconSpec.Kind.NONE) {
            Item item = itemOf(block);
            if (item == null) {
                return null;
            }
            // An ItemStack cannot hold a negative damage; the block gets the signed metadata all the same.
            spec = ItemIcons.block(block, new ItemStack(item, 1, Math.max(0, meta)), registry, meta, textures, modIcons);
        }
        return host(!vanilla && modIcons ? ColoredBlockIcons.borrowed(block, meta, spec) : spec);
    }

    /** The host of a block icon: a cube gives its three faces, a flat picture is the same on every side. */
    static FacadeModel.Host host(IconSpec spec) {
        if (spec == null) {
            return null;
        }
        try {
            switch (spec.kind()) {
                case CUBE:
                    return FacadeModel.Host.of(spec.faces().get(0), spec.faces().get(1), spec.faces().get(2));
                case SPRITE:
                    return FacadeModel.Host.uniform(spec.faces().get(0));
                default:
                    return null;
            }
        } catch (IllegalArgumentException e) {
            return null; // a side without any layer
        }
    }

    private static Item itemOf(Block block) {
        try {
            return Item.getItemFromBlock(block);
        } catch (RuntimeException e) {
            return null; // a block that was never registered has no item
        }
    }
}
