package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.forge.v1_7_10.item.ghost.IconRegister;
import gregtech.api.interfaces.IIconContainer;
import gregtech.api.interfaces.IToolStats;
import gregtech.common.blocks.BlockMachines;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.IIcon;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tconstruct.library.tools.ToolCore;
import tconstruct.library.weaponry.BowBaseAmmo;
import tconstruct.weaponry.ammo.ArrowAmmo;
import tconstruct.weaponry.weapons.Shuriken;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.assertj.core.api.Assertions.assertThat;

/** The mods that draw their items in a way of their own: Tinkers' Construct tools and GregTech's icon containers. */
class ModIconProvidersTest {

    private static final List<ModTextures.Root> NO_FILES = Collections.emptyList();

    /** Looks like Tinkers' pickaxe: a head, a handle and an accessory. */
    public static class Pickaxe extends ToolCore {
        @Override
        public String getDefaultFolder() {
            return "pickaxe";
        }

        @Override
        public String getIconSuffix(int part) {
            switch (part) {
                case 0:
                    return "_pickaxe_head";
                case 1:
                    return "_pickaxe_head_broken";
                case 2:
                    return "_pickaxe_handle";
                case 3:
                    return "_pickaxe_accessory";
                default:
                    return "";
            }
        }
    }

    private static ItemStack tool(Pickaxe item, int head, int handle, int accessory, boolean broken) {
        ItemStack stack = new ItemStack(item);
        NBTTagCompound tags = new NBTTagCompound();
        NBTTagCompound tool = new NBTTagCompound();
        tool.setInteger("RenderHead", head);
        tool.setInteger("RenderHandle", handle);
        tool.setInteger("RenderAccessory", accessory);
        tool.setBoolean("Broken", broken);
        tags.setTag("InfiTool", tool);
        stack.setTagCompound(tags);
        return stack;
    }

    private static String first(IconSpec.Layer layer) {
        return layer.candidates().get(0);
    }

    // ------------------------------------------------------------------ Tinkers' Construct

    @Test
    void aToolIsRecognisedByItsBaseClass() {
        assertThat(TinkersIcons.isTool(new Pickaxe())).isTrue();
        assertThat(TinkersIcons.isTool(new net.minecraft.item.Item())).isFalse();
    }

    /** A mod jar that has iron's pictures of the head and accessory and pig iron's of the handle. */
    private static List<ModTextures.Root> dedicatedPictures(Path directory) throws IOException {
        Path folder = Files.createDirectories(directory.resolve("assets/tinker/textures/items/pickaxe"));
        for (String name : new String[] {"iron_pickaxe_head", "iron_pickaxe_head_broken", "iron_pickaxe_accessory",
            "pigiron_pickaxe_handle"}) {
            Files.write(folder.resolve(name + ".png"), new byte[0]);
        }
        return Collections.singletonList(ModTextures.scan(directory.toFile()));
    }

    @Test
    void aToolIsDrawnFromItsPartsInTheOrderTheClientStacksThem(@TempDir Path directory) throws IOException {
        Pickaxe item = new Pickaxe();

        IconSpec spec = TinkersIcons.tool(item, tool(item, 2, 12, 2, false), dedicatedPictures(directory));

        List<IconSpec.Layer> layers = spec.faces().get(0);
        assertThat(layers).hasSize(3);
        assertThat(first(layers.get(0))).as("the handle is the bottom layer").isEqualTo("tinker:items/pickaxe/pigiron_pickaxe_handle");
        assertThat(first(layers.get(1))).isEqualTo("tinker:items/pickaxe/iron_pickaxe_head");
        assertThat(first(layers.get(2))).isEqualTo("tinker:items/pickaxe/iron_pickaxe_accessory");
        assertThat(layers).as("a picture of its own is not tinted").allMatch(layer -> layer.tint() == -1);
    }

    @Test
    void aPartWithoutAPictureOfItsOwnIsTheBlankOneInTheMaterialsColour() {
        Pickaxe item = new Pickaxe();

        List<IconSpec.Layer> layers = TinkersIcons.tool(item, tool(item, 2, 12, 2, false), NO_FILES).faces().get(0);

        assertThat(first(layers.get(0))).isEqualTo("tinker:items/pickaxe/_pickaxe_handle");
        assertThat(layers.get(0).tint()).isEqualTo(0xF0A8A4);
        assertThat(layers.get(1).tint()).isEqualTo(0xD8D8D8);
    }

    @Test
    void aColourStoredOnTheToolWinsOverTheMaterials() {
        Pickaxe item = new Pickaxe();
        ItemStack stack = tool(item, 2, 2, 2, false);
        stack.getTagCompound().getCompoundTag("InfiTool").setInteger("HeadColor", 0x123456);

        List<IconSpec.Layer> layers = TinkersIcons.tool(item, stack, NO_FILES).faces().get(0);

        assertThat(layers.get(1).tint()).isEqualTo(0x123456);
        assertThat(layers.get(0).tint()).isEqualTo(0xD8D8D8);
    }

    @Test
    void aMaterialWithoutAPictureOfItsOwnFallsBackToTheDefaultPart() {
        Pickaxe item = new Pickaxe();

        IconSpec spec = TinkersIcons.tool(item, tool(item, 99, 99, 99, false), NO_FILES);

        assertThat(spec.faces().get(0).get(0).candidates()).containsExactly("tinker:items/pickaxe/_pickaxe_handle");
    }

    @Test
    void aBrokenToolShowsItsBrokenHead(@TempDir Path directory) throws IOException {
        Pickaxe item = new Pickaxe();

        IconSpec spec = TinkersIcons.tool(item, tool(item, 2, 2, 2, true), dedicatedPictures(directory));

        assertThat(first(spec.faces().get(0).get(1))).isEqualTo("tinker:items/pickaxe/iron_pickaxe_head_broken");
    }

    @Test
    void aToolWithoutItsNbtHasNothingToGoBy() {
        Pickaxe item = new Pickaxe();

        assertThat(TinkersIcons.tool(item, new ItemStack(item), NO_FILES)).isNull();
    }

    /** Looks like Tinkers' arrow: a head, a shaft that is not a tool material and a fletching that is none either. */
    public static class Arrow extends ArrowAmmo {
        @Override
        public String getDefaultFolder() {
            return "arrow";
        }

        @Override
        public String getIconSuffix(int part) {
            return part == 0 ? "_arrow_head" : part == 2 ? "_arrow_shaft" : part == 3 ? "_arrow_fletching" : "";
        }
    }

    @Test
    void anArrowsShaftAndFletchingAreNumberedApartFromTheToolMaterials(@TempDir Path directory) throws IOException {
        Path folder = Files.createDirectories(directory.resolve("assets/tinker/textures/items/arrow"));
        Files.write(folder.resolve("bone_arrow_shaft.png"), new byte[0]);
        Files.write(folder.resolve("slime_arrow_fletching.png"), new byte[0]);
        Arrow item = new Arrow();
        ItemStack stack = new ItemStack(item);
        NBTTagCompound tool = new NBTTagCompound();
        tool.setInteger("RenderHead", 2);
        tool.setInteger("RenderHandle", 1);
        tool.setInteger("RenderAccessory", 2);
        tool.setInteger("Ammo", 66);
        NBTTagCompound tags = new NBTTagCompound();
        tags.setTag("InfiTool", tool);
        stack.setTagCompound(tags);

        IconSpec arrows = TinkersIcons.tool(item, stack,
            Collections.singletonList(ModTextures.scan(directory.toFile())));
        List<IconSpec.Layer> layers = arrows.faces().get(0);

        assertThat(arrows.label()).as("how much is left").isEqualTo("66");

        assertThat(first(layers.get(0))).isEqualTo("tinker:items/arrow/bone_arrow_shaft");
        assertThat(first(layers.get(2))).isEqualTo("tinker:items/arrow/slime_arrow_fletching");
        assertThat(layers.get(0).tint()).isEqualTo(-1);
        assertThat(layers.get(2).tint()).isEqualTo(-1);
    }

    /** Looks like Tinkers' shortbow: the handle's place holds the string. */
    public static class Shortbow extends BowBaseAmmo {
        @Override
        public String getDefaultFolder() {
            return "shortbow";
        }

        @Override
        public String getIconSuffix(int part) {
            return part == 0 ? "_bow_top" : part == 2 ? "_bowstring" : part == 3 ? "_bow_bottom" : "";
        }
    }

    @Test
    void aBowsStringIsThePlainOneInTheStringsColour() {
        Shortbow item = new Shortbow();
        ItemStack stack = new ItemStack(item);
        NBTTagCompound tool = new NBTTagCompound();
        tool.setInteger("RenderHead", 2);
        tool.setInteger("RenderHandle", 0);
        tool.setInteger("RenderAccessory", 2);
        NBTTagCompound tags = new NBTTagCompound();
        tags.setTag("InfiTool", tool);
        stack.setTagCompound(tags);

        IconSpec.Layer string = TinkersIcons.tool(item, stack, NO_FILES).faces().get(0).get(0);

        assertThat(string.candidates()).containsExactly("tinker:items/shortbow/_bowstring");
        assertThat(string.tint()).isEqualTo(0xEEEEEE);
    }

    /** Looks like Tinkers' shuriken: the same blade in all four places. */
    public static class Star extends Shuriken {
        @Override
        public int getPartAmount() {
            return 4;
        }

        @Override
        public String getDefaultFolder() {
            return "shuriken";
        }

        @Override
        public String getIconSuffix(int part) {
            return part == 1 ? "" : "_shuriken";
        }
    }

    @Test
    void aShurikensFourBladesAreTheOneFlippedEachWay() {
        Star item = new Star();
        ItemStack stack = new ItemStack(item);
        NBTTagCompound tags = new NBTTagCompound();
        tags.setTag("InfiTool", new NBTTagCompound());
        stack.setTagCompound(tags);

        List<IconSpec.Layer> blades = TinkersIcons.tool(item, stack, NO_FILES).faces().get(0);

        assertThat(blades).extracting(IconSpec.Layer::mirroredLeftToRight).containsExactly(true, false, false, true);
        assertThat(blades).extracting(IconSpec.Layer::mirroredTopToBottom).containsExactly(false, false, true, true);
    }

    @Test
    void aShieldBuiltWithAFourthPartShowsItThoughTheServerCountsThree() {
        gmail.Lance5057.items.HeaterShield item = mock(gmail.Lance5057.items.HeaterShield.class);
        when(item.getDefaultFolder()).thenReturn("heatershield");
        when(item.getPartAmount()).thenReturn(3);
        when(item.getIconSuffix(org.mockito.ArgumentMatchers.anyInt()))
            .thenAnswer(call -> "_part" + call.getArgument(0));
        NBTTagCompound built = new NBTTagCompound();
        ItemStack stack = new ItemStack((Item) item);
        NBTTagCompound tags = new NBTTagCompound();
        tags.setTag("InfiTool", built);
        stack.setTagCompound(tags);

        assertThat(TinkersIcons.tool(item, stack, NO_FILES).faces().get(0)).hasSize(3);
        built.setInteger("RenderExtra", 16);
        assertThat(TinkersIcons.tool(item, stack, NO_FILES).faces().get(0)).hasSize(4);
    }

    @Test
    void aColourTheServerHasNoMapForIsTheInventorysGrassOrFoliage() {
        Block grass = mock(Block.class);
        when(grass.getMaterial()).thenReturn(Material.grass);
        Block leaves = mock(Block.class);
        when(leaves.getMaterial()).thenReturn(Material.leaves);

        assertThat(IconReplay.colourOfBlock(grass, 0)).isEqualTo(ItemIcons.GRASS);
        assertThat(IconReplay.colourOfBlock(leaves, 0)).isEqualTo(ItemIcons.FOLIAGE);
        assertThat(IconReplay.colourOfBlock(grass, 0x123456)).isEqualTo(0x123456);
    }

    @Test
    void etherealGlassOnItsOwnIsDrawnFromItsCornersPicture() {
        IconSpec dark = ColoredBlockIcons.connectedGlass(new com.rwtema.extrautils.block.BlockEtherealStone(), 2);

        assertThat(first(dark.faces().get(0).get(0)))
            .isEqualTo("extrautils:blocks/ConnectedTextures/etherealdarkglass_corners");
        assertThat(ColoredBlockIcons.connectedGlass(mock(Block.class), 2)).isNull();
    }

    @Test
    void aFrameLendsItsTextureWithoutTheColourOfItsItem() {
        IconSpec.Layer green = IconSpec.Layer.tinted(0x103010, "gregtech:blocks/materialicons/NONE/frameGt");
        IconSpec coloured = IconSpec.cube(green, green, green);

        IconSpec borrowed = ColoredBlockIcons.borrowed(new gregtech.common.blocks.BlockFrameBox(), 96, coloured);

        assertThat(borrowed.faces()).allSatisfy(face -> assertThat(face.get(0).tint()).isEqualTo(0xFFFFFF));
        assertThat(ColoredBlockIcons.borrowed(mock(Block.class), 96, coloured)).isSameAs(coloured);
    }

    @Test
    void aMetalPostAndABrickAreTheirTileOfTheSheet(@TempDir Path directory) throws IOException {
        Path blocks = Files.createDirectories(directory.resolve("assets/railcraft/textures/blocks"));
        Files.write(blocks.resolve("post.metal.painted.png"), new byte[0]);
        Files.write(blocks.resolve("brick.sandy.png"), new byte[0]);
        List<ModTextures.Root> roots = Collections.singletonList(ModTextures.scan(directory.toFile()));

        IconSpec.Layer post = RailcraftIcons.sheet("Railcraft:post.metal", 15, roots).faces().get(0).get(0);
        IconSpec.Layer brick = RailcraftIcons.sheet("Railcraft:brick.sandy", 9, roots).faces().get(1).get(0);

        assertThat(post.columns()).isEqualTo(16);
        assertThat(post.tile()).isEqualTo(15);
        assertThat(first(post)).isEqualTo("railcraft:blocks/post.metal.painted");
        assertThat(brick.columns()).isEqualTo(6);
        assertThat(brick.tile()).isZero(); // as the block does with a metadata it has no variant for
        assertThat(RailcraftIcons.sheet("Railcraft:brick.nether", 0, roots)).isNull();
        assertThat(RailcraftIcons.sheet("Railcraft:machine.zeta", 0, roots)).isNull();
    }

    // ------------------------------------------------------------------ GregTech

    /** Looks like a texture set container: private name fields, as the client builds them. */
    static final class TextureSetContainer {
        private final String iconName = "gregtech:materialicons/METALLIC/dust";
        private final String iconOverlayName = "gregtech:materialicons/METALLIC/dust_OVERLAY";
        private final String fallbackIconName = "gregtech:materialicons/NONE/dust";
        private final String fallbackIconOverlayName = "gregtech:materialicons/NONE/dust_OVERLAY";
    }

    static final class CustomContainer {
        String mIconName = "gregtech:iconsets/MORTAR";
    }

    @Test
    void aContainerGivesItsNameAndItsFallbackSoTheFirstExistingFileIsDrawn() {
        IIcon icon = GregTechIcons.container(new TextureSetContainer(), false);
        IIcon overlay = GregTechIcons.container(new TextureSetContainer(), true);

        assertThat(((IconRegister.Named) icon).iconName())
            .isEqualTo("gregtech:materialicons/METALLIC/dust|gregtech:materialicons/NONE/dust");
        assertThat(((IconRegister.Named) overlay).iconName())
            .isEqualTo("gregtech:materialicons/METALLIC/dust_OVERLAY|gregtech:materialicons/NONE/dust_OVERLAY");
        assertThat(((IconRegister.Named) icon).atlas()).isEqualTo(IconRegister.Atlas.ITEMS);
    }

    @Test
    void aSimplerContainerHasJustOneName() {
        IIcon icon = GregTechIcons.container(new CustomContainer(), false);

        assertThat(((IconRegister.Named) icon).iconName()).isEqualTo("gregtech:iconsets/MORTAR");
        assertThat(GregTechIcons.container(new CustomContainer(), true)).as("no overlay name").isNull();
    }

    @Test
    void somethingThatIsNotAContainerGivesNothing() {
        assertThat(GregTechIcons.container(new Object(), false)).isNull();
    }

    @Test
    void aTextureSetFactoryCallBecomesAContainerNamingTheSetAndTheNoSetFallback() {
        Object container = GregTechIcons.make("textureSet", false, new String[] {"gregtech", "METALLIC", "/dust"});

        IIcon icon = GregTechIcons.container(container, false);
        IIcon overlay = GregTechIcons.container(container, true);

        assertThat(((IconRegister.Named) icon).iconName())
            .isEqualTo("gregtech:materialicons/METALLIC/dust|gregtech:materialicons/NONE/dust");
        assertThat(((IconRegister.Named) overlay).iconName())
            .isEqualTo("gregtech:materialicons/METALLIC/dust_OVERLAY|gregtech:materialicons/NONE/dust_OVERLAY");
        assertThat(((IconRegister.Named) icon).atlas()).isEqualTo(IconRegister.Atlas.ITEMS);
    }

    @Test
    void aCustomFactoryCallOnABlockIsDrawnFromTheBlockAtlas() {
        Object container = GregTechIcons.make("custom", true, new String[] {"gregtech", "iconsets/MORTAR"});

        IIcon icon = GregTechIcons.container(container, false);

        assertThat(((IconRegister.Named) icon).iconName()).isEqualTo("gregtech:iconsets/MORTAR");
        assertThat(((IconRegister.Named) icon).atlas()).isEqualTo(IconRegister.Atlas.BLOCKS);
    }

    public static class GregTechTool extends Item {
        public IToolStats getToolStats(ItemStack stack) {
            return new IToolStats() {
                @Override
                public IIconContainer getIcon(boolean head, ItemStack item) {
                    if (!head && item.getItemDamage() == 1) {
                        return null;
                    }
                    return (IIconContainer) GregTechIcons.make("textureSet", false,
                        new String[] {"gregtech", "METALLIC", head ? "/toolWrench" : "/toolHandle"});
                }

                @Override
                public short[] getRGBa(boolean head, ItemStack item) {
                    return head ? new short[] {120, 130, 140} : new short[] {60, 40, 20};
                }
            };
        }
    }

    @Test
    void gregTechToolsUseTheHandleAndHeadTexturesAndTheirOwnTints() {
        GregTechTool item = new GregTechTool();
        List<IconSpec.Layer> layers = GregTechIcons.tool(item, new ItemStack(item), NO_FILES).faces().get(0);

        assertThat(layers).extracting(IconSpec.Layer::texture).containsExactly(
            "gregtech:items/materialicons/METALLIC/toolHandle",
            "gregtech:items/materialicons/METALLIC/toolHandle_OVERLAY",
            "gregtech:items/materialicons/METALLIC/toolWrench",
            "gregtech:items/materialicons/METALLIC/toolWrench_OVERLAY");
        assertThat(layers).extracting(IconSpec.Layer::tint).containsExactly(0x3C2814, -1, 0x78828C, -1);
    }

    @Test
    void aGregTechToolCanHaveOnlyAHead() {
        GregTechTool item = new GregTechTool();
        List<IconSpec.Layer> layers = GregTechIcons.tool(item, new ItemStack(item, 1, 1), NO_FILES).faces().get(0);

        assertThat(layers).hasSize(2);
        assertThat(layers.get(0).candidates()).contains("gregtech:items/materialicons/NONE/toolWrench");
    }

    @Test
    void gregTechsMachineBlockIsRecognisedAsDrawnByTheClient() {
        assertThat(GregTechBlockIcons.isMachine(new BlockMachines())).isTrue();
        assertThat(GregTechBlockIcons.isMachine(new BlockMachines() { })).as("a subclass").isTrue();
    }

    @Test
    void otherBlocksAreNotTakenForMachines() {
        assertThat(GregTechBlockIcons.isMachine(new Block(Material.rock) { })).isFalse();
        assertThat(GregTechBlockIcons.isMachine(null)).isFalse();
    }
}
