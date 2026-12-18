package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.core.item.IconSpec.Box;
import dev.robothanzo.discordsync.core.item.IconSpec.Face;
import dev.robothanzo.discordsync.core.item.IconSpec.Layer;
import bartworks.system.material.BWMetaGeneratedOres;
import gregtech.api.interfaces.ITexture;
import gregtech.common.blocks.BlockOresAbstractLegacy;
import gregtech.common.blocks.GTBlockOre;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.IIcon;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** What a BuildCraft facade item's NBT says, and what the facade it makes shows. */
class BuildCraftFacadeIconsTest {

    // ------------------------------------------------------------------ NBT

    private static NBTTagCompound entry(String block, int meta, boolean hollow, boolean wire) {
        NBTTagCompound tag = new NBTTagCompound();
        if (block != null) {
            tag.setString("block", block);
        }
        tag.setByte("metadata", (byte) meta);
        if (hollow) {
            tag.setBoolean("hollow", true);
        }
        if (wire) {
            tag.setByte("wire", (byte) 1);
        }
        return tag;
    }

    private static NBTTagCompound facade(int type, NBTTagCompound... states) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setByte("type", (byte) type);
        NBTTagList list = new NBTTagList();
        for (NBTTagCompound state : states) {
            list.appendTag(state);
        }
        tag.setTag("states", list);
        return tag;
    }

    @Test
    void theFirstStateOfABasicFacadeIsTheOneShown() {
        NBTTagCompound tag = facade(0, entry("minecraft:planks", 2, false, false), entry("minecraft:stone", 0, false, false));

        BuildCraftFacadeIcons.State state = BuildCraftFacadeIcons.state(tag);

        assertThat(state.block).isEqualTo("minecraft:planks");
        assertThat(state.meta).isEqualTo(2);
        assertThat(state.hollow).isFalse();
        assertThat(state.wired).isFalse();
    }

    @Test
    void theHollowFlagIsRead() {
        BuildCraftFacadeIcons.State state = BuildCraftFacadeIcons.state(facade(0, entry("minecraft:stone", 0, true, false)));

        assertThat(state.hollow).isTrue();
    }

    @Test
    void theMetadataIsASignedByteAsInBuildCraft() {
        // 156 is stored as the byte -100; the item's damage cannot hold it, but the block is asked for exactly this
        BuildCraftFacadeIcons.State state = BuildCraftFacadeIcons.state(facade(0, entry("gt:frame", -100, false, false)));

        assertThat(state.meta).isEqualTo(-100);
    }

    @Test
    void aPhasedFacadeShowsTheStateWithoutAWire() {
        // the first state is the facade's own block, the second the one with the wire attached; either may come first
        NBTTagCompound wired = entry("minecraft:glass", 0, false, true);
        NBTTagCompound plain = entry("minecraft:stone", 3, false, false);

        assertThat(BuildCraftFacadeIcons.state(facade(1, wired, plain)).block).isEqualTo("minecraft:stone");
        assertThat(BuildCraftFacadeIcons.state(facade(1, plain, wired)).block).isEqualTo("minecraft:stone");
        assertThat(BuildCraftFacadeIcons.state(facade(1, plain, wired)).meta).isEqualTo(3);
    }

    @Test
    void aPhasedFacadeWhoseStatesAllHaveWiresShowsTheFirst() {
        NBTTagCompound a = entry("minecraft:glass", 0, false, true);
        NBTTagCompound b = entry("minecraft:stone", 0, false, true);

        assertThat(BuildCraftFacadeIcons.state(facade(1, a, b)).block).isEqualTo("minecraft:glass");
    }

    @Test
    void aBasicFacadeIgnoresTheWiresOfItsStates() {
        NBTTagCompound wired = entry("minecraft:glass", 0, false, true);
        NBTTagCompound plain = entry("minecraft:stone", 0, false, false);

        assertThat(BuildCraftFacadeIcons.state(facade(0, wired, plain)).block).isEqualTo("minecraft:glass");
    }

    @Test
    void aFacadeWithoutATypeIsABasicOne() {
        NBTTagCompound tag = facade(0, entry("a:b", 0, false, true), entry("a:c", 0, false, false));
        tag.removeTag("type");

        assertThat(BuildCraftFacadeIcons.state(tag).block).isEqualTo("a:b");
    }

    @Test
    void theOldestTagShapeNamesOneBlockAndItsMetadata() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("name", "minecraft:wool");
        tag.setInteger("meta", 14);

        BuildCraftFacadeIcons.State state = BuildCraftFacadeIcons.state(tag);

        assertThat(state.block).isEqualTo("minecraft:wool");
        assertThat(state.meta).isEqualTo(14);
    }

    @Test
    void noStateMeansNoPicture() {
        assertThat(BuildCraftFacadeIcons.state(null)).isNull();
        assertThat(BuildCraftFacadeIcons.state(new NBTTagCompound())).isNull();
        assertThat(BuildCraftFacadeIcons.state(facade(0))).as("an empty state list").isNull();
    }

    @Test
    void aStateWithoutABlockIsKeptSoThatTheCallerCanSeeThereIsNothingToDraw() {
        BuildCraftFacadeIcons.State state = BuildCraftFacadeIcons.state(facade(0, entry(null, 0, false, false)));

        assertThat(state.block).isNull();
    }

    @Test
    void aFacadeWhoseHostIsNotKnownToTheGameHasNoPictureOfItsOwn() {
        ItemStack stack = new ItemStack((net.minecraft.item.Item) null, 1, 0);
        stack.setTagCompound(facade(0, entry("nosuchmod:nosuchblock", 0, false, false)));

        assertThat(BuildCraftFacadeIcons.resolve(stack, true)).isNull();
    }

    @Test
    void aFacadeWithoutATagHasNoPictureOfItsOwn() {
        assertThat(BuildCraftFacadeIcons.resolve(new ItemStack((net.minecraft.item.Item) null, 1, 0), true)).isNull();
    }

    @Test
    void onlyTheFacadeItemIsRecognised() {
        assertThat(BuildCraftFacadeIcons.is("BuildCraft|Transport:pipeFacade")).isTrue();
        assertThat(BuildCraftFacadeIcons.is("BuildCraft|Transport:pipeWire")).isFalse();
        assertThat(BuildCraftFacadeIcons.is("minecraft:stone")).isFalse();
    }

    // ------------------------------------------------------------------ what the host shows

    /** A mod block whose picture depends on the side and the metadata, with a tint. */
    public static class Machine extends Block {
        private IIcon top;
        private IIcon side;
        private IIcon east;
        private IIcon negative;

        public Machine() {
            super(Material.rock);
        }

        @Override
        @SideOnly(Side.CLIENT)
        public void registerBlockIcons(IIconRegister register) {
            top = register.registerIcon("gemmod:machine_top");
            side = register.registerIcon("gemmod:machine_side");
            east = register.registerIcon("gemmod:machine_east");
            negative = register.registerIcon("gemmod:machine_negative");
        }

        @Override
        @SideOnly(Side.CLIENT)
        public IIcon getIcon(int face, int meta) {
            return meta < 0 ? negative : (face == 1 ? top : (face == 5 ? east : side));
        }

        @Override
        @SideOnly(Side.CLIENT)
        public int getRenderColor(int meta) {
            return meta < 0 ? 0x3366FF : 0xFFFFFF;
        }
    }

    /** The same block, drawn in a non-opaque material, as glass is. */
    public static class Pane extends Machine {
        @Override
        public Material getMaterial() {
            return Material.glass;
        }
    }

    public static class NoMaterial extends Machine {
        @Override
        public Material getMaterial() {
            return null;
        }
    }

    public static class LegacyOre extends BlockOresAbstractLegacy {
    }

    public static class Mystery extends Block {
        public Mystery() {
            super(Material.rock);
        }
    }

    private static BuildCraftFacadeIcons.State state(String block, int meta, boolean hollow) {
        return new BuildCraftFacadeIcons.State(block, meta, hollow, false);
    }

    private static String name(Layer layer) {
        return layer.candidates().get(0);
    }

    @Test
    void aModBlockShowsWhatItsOwnCodeShowsOnEachSide() {
        IconSpec spec = BuildCraftFacadeIcons.model(new Machine(), state("gemmod:machine", 0, false), true);

        Box panel = spec.boxes().get(spec.boxes().size() - 1);
        assertThat(spec.kind()).isEqualTo(IconSpec.Kind.MODEL);
        assertThat(name(panel.layers(Face.UP).get(0))).isEqualTo("gemmod:blocks/machine_top");
        assertThat(name(panel.layers(Face.SOUTH).get(0))).isEqualTo("gemmod:blocks/machine_side");
        assertThat(name(panel.layers(Face.EAST).get(0))).isEqualTo("gemmod:blocks/machine_east");
    }

    @Test
    void aNegativeMetadataReachesTheBlockUnchangedAndItsTintComesWithIt() {
        IconSpec spec = BuildCraftFacadeIcons.model(new Machine(), state("gemmod:machine", -100, false), true);

        Box panel = spec.boxes().get(spec.boxes().size() - 1);
        assertThat(name(panel.layers(Face.SOUTH).get(0))).as("getIcon saw the signed metadata")
            .isEqualTo("gemmod:blocks/machine_negative");
        assertThat(panel.layers(Face.UP).get(0).tint()).as("getRenderColor of the signed metadata, lit up by 1.32 on the top")
            .isEqualTo(0x4387FF);
        // and the sides are darker than the top by the facade's own lighting
        assertThat(panel.layers(Face.SOUTH).get(0).tint() >> 16 & 0xFF).isLessThan(0x33);
    }

    @Test
    void anOpaqueHostGetsTheStubAndAHollowOrGlassHostDoesNot() {
        assertThat(BuildCraftFacadeIcons.model(new Machine(), state("gemmod:machine", 0, false), true).boxes())
            .hasSize(2);
        assertThat(BuildCraftFacadeIcons.model(new Machine(), state("gemmod:machine", 0, true), true).boxes())
            .as("hollow").hasSize(6);
        assertThat(BuildCraftFacadeIcons.model(new Pane(), state("gemmod:pane", 0, false), true).boxes())
            .as("glass").hasSize(1);
    }

    @Test
    void aBlockWithoutAMaterialCountsAsOpaqueLikeInTheOriginal() {
        assertThat(BuildCraftFacadeIcons.opaque(new NoMaterial())).isTrue();
        assertThat(BuildCraftFacadeIcons.opaque(new Machine())).isTrue();
        assertThat(BuildCraftFacadeIcons.opaque(new Pane())).isFalse();
    }

    @Test
    void theFacadePrefersACapturedPictureWhenThePackHasOne() {
        IconSpec spec = BuildCraftFacadeIcons.model(new Machine(), state("gemmod:machine", 0, false), true);

        assertThat(spec.fallbackFirst()).isTrue();
        assertThat(spec.withFallback(Layer.of("discordsync:captured")).fallbackFirst())
            .as("the sprite the caller adds does not change the order").isTrue();
    }

    @Test
    void aVanillaHostComesFromTheVanillaTableWhateverTheMetadata() {
        // BlockPlanks metadata 2 is birch; the host is read from the table, not by running the block's own code
        IconSpec birch = BuildCraftFacadeIcons.model(new Mystery(), state("minecraft:planks", 2, false), false);

        Box panel = birch.boxes().get(birch.boxes().size() - 1);
        assertThat(name(panel.layers(Face.SOUTH).get(0))).isEqualTo("minecraft:blocks/planks_birch");
        assertThat(name(panel.layers(Face.UP).get(0))).isEqualTo("minecraft:blocks/planks_birch");
    }

    @Test
    void aNegativeMetadataOfAVanillaHostStaysInsideTheTable() {
        IconSpec wool = BuildCraftFacadeIcons.model(new Mystery(), state("minecraft:wool", -100, false), false);

        Box panel = wool.boxes().get(wool.boxes().size() - 1);
        assertThat(name(panel.layers(Face.SOUTH).get(0))).isEqualTo("minecraft:blocks/wool_colored_white");
    }

    @Test
    void aFlatVanillaHostShowsItsPictureOnEverySide() {
        IconSpec pane = BuildCraftFacadeIcons.model(new Mystery(), state("minecraft:glass_pane", 0, false), false);

        Box panel = pane.boxes().get(pane.boxes().size() - 1);
        for (Face face : new Face[] {Face.UP, Face.SOUTH, Face.EAST}) {
            assertThat(name(panel.layers(face).get(0))).isEqualTo("minecraft:blocks/glass");
        }
    }

    @Test
    void aVanillaHostTheGameDrawsWithoutATexturesHasNoFacadePicture() {
        assertThat(BuildCraftFacadeIcons.model(new Mystery(), state("minecraft:chest", 0, false), false)).isNull();
    }

    @Test
    void aModHostThatCannotBeReplayedAndHasNoItemHasNoFacadePicture() {
        // no replay (the server runs without mod icon code) and no item to guess a name from
        assertThat(BuildCraftFacadeIcons.model(new Mystery(), state("gemmod:mystery", 0, false), false)).isNull();
    }

    @Test
    void aLegacyGregTechOreIsPlainStoneBecauseThatIsWhatItsIconCodeAnswers() {
        IconSpec spec = BuildCraftFacadeIcons.model(new LegacyOre(), state("gregtech:gt.blockores", 5, false), true);

        Box panel = spec.boxes().get(spec.boxes().size() - 1);
        for (Face face : new Face[] {Face.UP, Face.SOUTH, Face.EAST}) {
            assertThat(name(panel.layers(face).get(0))).isEqualTo("minecraft:blocks/stone");
        }
    }

    // ------------------------------------------------------------------ GregTech's and BartWorks' ores

    /** One of GregTech's textures: it holds the icon container it draws and the colour it is tinted with. */
    public static class StubTexture implements ITexture {
        final Object mIconContainer;
        final short[] mRGBa;

        StubTexture(String iconName, short[] rgba) {
            this.mIconContainer = iconName == null ? null : new BlockIcons(iconName);
            this.mRGBa = rgba;
        }
    }

    /** A container of icons: what makes it one of a block's is the name of its class. */
    public static class BlockIcons {
        final String iconName;

        BlockIcons(String iconName) {
            this.iconName = iconName;
        }
    }

    /** What an ore block says about each of its six sides: the stone it sits in, and the ore on top of it. */
    private static ITexture[][] ore(StubTexture stone, StubTexture ore) {
        ITexture[][] sides = new ITexture[6][];
        for (int side = 0; side < sides.length; side++) {
            sides[side] = new ITexture[] {stone, ore};
        }
        return sides;
    }

    private static final StubTexture STONE = new StubTexture("gregtech:stone", null);
    private static final StubTexture RED_ORE = new StubTexture("gregtech:ore", new short[] {255, 0, 0, 0});

    @AfterEach
    void resetTheStubs() throws ReflectiveOperationException {
        GTBlockOre.textures = null;
        BWMetaGeneratedOres.textures = null;
        Map<Object, Object> registry = registryMap();
        for (String name : registered) {
            registry.remove(name);
        }
        registered.clear();
    }

    @Test
    void theBlocksOfGregTechAndBartWorksOresAreRecognisedByTheirNames() {
        assertThat(BuildCraftFacadeIcons.origin(GTBlockOre.class)).isEqualTo(BuildCraftFacadeIcons.Origin.STONE_BASE);
        assertThat(BuildCraftFacadeIcons.origin(BWMetaGeneratedOres.class))
            .isEqualTo(BuildCraftFacadeIcons.Origin.STONE_BASE);
        assertThat(BuildCraftFacadeIcons.origin(new GTBlockOre() { }.getClass()))
            .as("a subclass of an ore block").isEqualTo(BuildCraftFacadeIcons.Origin.STONE_BASE);
        assertThat(BuildCraftFacadeIcons.origin(LegacyOre.class)).isEqualTo(BuildCraftFacadeIcons.Origin.LEGACY_STONE);
        assertThat(BuildCraftFacadeIcons.origin(Machine.class)).isEqualTo(BuildCraftFacadeIcons.Origin.ITEM_LOOK);
        assertThat(BuildCraftFacadeIcons.origin(Block.class)).isEqualTo(BuildCraftFacadeIcons.Origin.ITEM_LOOK);
        assertThat(BuildCraftFacadeIcons.origin(null)).isEqualTo(BuildCraftFacadeIcons.Origin.ITEM_LOOK);
    }

    @Test
    void anOreBlockShowsItsStoneAndNotTheOreBecauseThatIsWhatItsGetIconAnswers() {
        GTBlockOre.textures = ore(STONE, RED_ORE);

        IconSpec spec = BuildCraftFacadeIcons.model(new GTBlockOre(), state("gregtech:gt.blockores2", -100, false), true);

        Box panel = spec.boxes().get(spec.boxes().size() - 1);
        for (Face face : new Face[] {Face.UP, Face.SOUTH, Face.EAST}) {
            assertThat(panel.layers(face)).as("only the stone, not the ore over it").hasSize(1);
            assertThat(panel.layers(face).get(0).candidates()).contains("gregtech:blocks/stone");
        }
        assertThat(spec.boxes()).as("a rock, so the stub of the pipe is there").hasSize(2);
    }

    @Test
    void aBartWorksOreBlockIsTreatedTheSame() {
        BWMetaGeneratedOres.textures = ore(STONE, RED_ORE);

        IconSpec spec = BuildCraftFacadeIcons.model(new BWMetaGeneratedOres(),
            state("bartworks:bw.blockores.01", 7, true), true);

        assertThat(spec.boxes()).as("hollow").hasSize(6);
        for (Box box : spec.boxes()) {
            for (Face face : new Face[] {Face.UP, Face.SOUTH, Face.EAST}) {
                assertThat(box.layers(face).size()).as("the ore is not drawn").isLessThanOrEqualTo(1);
                for (Layer layer : box.layers(face)) {
                    assertThat(layer.candidates()).contains("gregtech:blocks/stone");
                }
            }
        }
    }

    @Test
    void anOreBlockWhoseStoneHasNoPictureHasNoFacadePictureAtAll() {
        // not the ore instead: the stone type is unknown, the ore is not what the facade shows
        GTBlockOre.textures = ore(new StubTexture(null, null), RED_ORE);

        assertThat(BuildCraftFacadeIcons.model(new GTBlockOre(), state("gregtech:gt.blockores7", 0, false), true)).isNull();
    }

    @Test
    void anOreBlockCannotBeReadWithoutRunningItsCode() {
        GTBlockOre.textures = ore(STONE, RED_ORE);

        assertThat(BuildCraftFacadeIcons.model(new GTBlockOre(), state("gregtech:gt.blockores2", 0, false), false)).isNull();
    }

    // ------------------------------------------------------------------ resolve, with the game's registry

    private final List<String> registered = new ArrayList<String>();

    @SuppressWarnings("unchecked")
    private static Map<Object, Object> registryMap() throws ReflectiveOperationException {
        Field field = net.minecraft.util.RegistrySimple.class.getDeclaredField("registryObjects");
        field.setAccessible(true);
        return (Map<Object, Object>) field.get(Block.blockRegistry);
    }

    private void register(String name, Block block) throws ReflectiveOperationException {
        registryMap().put(name, block);
        registered.add(name);
    }

    private static ItemStack facadeOf(NBTTagCompound tag) {
        ItemStack stack = new ItemStack((net.minecraft.item.Item) null, 1, 0);
        stack.setTagCompound(tag);
        return stack;
    }

    @Test
    void resolveFindsTheHostInTheRegistryAndDrawsIt() throws ReflectiveOperationException {
        register("gemmod:machine", new Machine());

        IconSpec spec = BuildCraftFacadeIcons.resolve(facadeOf(facade(0, entry("gemmod:machine", 3, false, false))), true);

        assertThat(spec.kind()).isEqualTo(IconSpec.Kind.MODEL);
        assertThat(spec.fallbackFirst()).as("a captured picture still wins when the pack has one").isTrue();
        assertThat(spec.boxes()).hasSize(2);
        Box panel = spec.boxes().get(1);
        assertThat(name(panel.layers(Face.UP).get(0))).isEqualTo("gemmod:blocks/machine_top");
        assertThat(name(panel.layers(Face.SOUTH).get(0))).isEqualTo("gemmod:blocks/machine_side");
        assertThat(name(panel.layers(Face.EAST).get(0))).isEqualTo("gemmod:blocks/machine_east");
    }

    @Test
    void resolveHandsTheSignedMetadataAndTheHollowFlagOn() throws ReflectiveOperationException {
        register("gemmod:machine", new Machine());

        IconSpec spec = BuildCraftFacadeIcons.resolve(facadeOf(facade(0, entry("gemmod:machine", -100, true, false))), true);

        assertThat(spec.boxes()).as("a hollow facade is six boxes and has no stub").hasSize(6);
        Box column = spec.boxes().get(2);
        assertThat(name(column.layers(Face.SOUTH).get(0))).isEqualTo("gemmod:blocks/machine_negative");
    }

    @Test
    void resolveOfAnOreHostShowsItsStone() throws ReflectiveOperationException {
        register("gregtech:gt.blockores2", new GTBlockOre());
        GTBlockOre.textures = ore(STONE, RED_ORE);

        IconSpec spec = BuildCraftFacadeIcons.resolve(facadeOf(facade(0, entry("gregtech:gt.blockores2", 11, false, false))),
            true);

        Box panel = spec.boxes().get(spec.boxes().size() - 1);
        assertThat(panel.layers(Face.SOUTH)).hasSize(1);
        assertThat(panel.layers(Face.SOUTH).get(0).candidates()).contains("gregtech:blocks/stone");
    }

    @Test
    void resolveOfAHostTheRegistryDoesNotKnowIsNull() {
        assertThat(BuildCraftFacadeIcons.resolve(facadeOf(facade(0, entry("gemmod:nothing", 0, false, false))), true))
            .isNull();
    }

    @Test
    void resolveOfAHostWithoutAPictureIsNull() throws ReflectiveOperationException {
        register("gemmod:mystery", new Mystery());

        assertThat(BuildCraftFacadeIcons.resolve(facadeOf(facade(0, entry("gemmod:mystery", 0, false, false))), true))
            .isNull();
    }

    @Test
    void resolveOfAVanillaHostNeedsNoRunningOfModCode() throws ReflectiveOperationException {
        register("minecraft:planks", new Mystery());

        IconSpec spec = BuildCraftFacadeIcons.resolve(facadeOf(facade(0, entry("minecraft:planks", 1, false, false))), false);

        Box panel = spec.boxes().get(spec.boxes().size() - 1);
        assertThat(name(panel.layers(Face.SOUTH).get(0))).isEqualTo("minecraft:blocks/planks_spruce");
    }

    @Test
    void theHostOfACubeIsItsThreeFacesAndOfASpriteItsPicture() {
        Layer top = Layer.of("t:blocks/top");
        Layer left = Layer.of("t:blocks/left");
        Layer right = Layer.of("t:blocks/right");

        FacadeModel.Host cube = BuildCraftFacadeIcons.host(IconSpec.cube(top, left, right));
        FacadeModel.Host sprite = BuildCraftFacadeIcons.host(IconSpec.sprite(left));

        assertThat(cube.top()).containsExactly(top);
        assertThat(cube.south()).containsExactly(left);
        assertThat(cube.east()).containsExactly(right);
        assertThat(sprite.top()).containsExactly(left);
        assertThat(sprite.east()).containsExactly(left);
        assertThat(BuildCraftFacadeIcons.host(IconSpec.none())).isNull();
        assertThat(BuildCraftFacadeIcons.host((IconSpec) null)).isNull();
        assertThat(BuildCraftFacadeIcons.host(IconSpec.model(Box.of(0, 0, 0, 1, 1, 1).all(top)))).isNull();
    }
}
