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
import tconstruct.library.tools.ToolCore;

import java.util.Collections;
import java.util.List;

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

    @Test
    void aToolIsDrawnFromItsPartsInTheOrderTheClientStacksThem() {
        Pickaxe item = new Pickaxe();

        IconSpec spec = TinkersIcons.tool(item, tool(item, 2, 12, 2, false), NO_FILES);

        List<IconSpec.Layer> layers = spec.faces().get(0);
        assertThat(layers).hasSize(3);
        assertThat(first(layers.get(0))).as("the handle is the bottom layer").isEqualTo("tinker:items/pickaxe/pigiron_pickaxe_handle");
        assertThat(first(layers.get(1))).isEqualTo("tinker:items/pickaxe/iron_pickaxe_head");
        assertThat(first(layers.get(2))).isEqualTo("tinker:items/pickaxe/iron_pickaxe_accessory");
    }

    @Test
    void aMaterialWithoutAPictureOfItsOwnFallsBackToTheDefaultPart() {
        Pickaxe item = new Pickaxe();

        IconSpec spec = TinkersIcons.tool(item, tool(item, 99, 99, 99, false), NO_FILES);

        assertThat(spec.faces().get(0).get(0).candidates()).containsExactly("tinker:items/pickaxe/_pickaxe_handle");
    }

    @Test
    void aBrokenToolShowsItsBrokenHead() {
        Pickaxe item = new Pickaxe();

        IconSpec spec = TinkersIcons.tool(item, tool(item, 2, 2, 2, true), NO_FILES);

        assertThat(first(spec.faces().get(0).get(1))).isEqualTo("tinker:items/pickaxe/iron_pickaxe_head_broken");
    }

    @Test
    void aToolWithoutItsNbtHasNothingToGoBy() {
        Pickaxe item = new Pickaxe();

        assertThat(TinkersIcons.tool(item, new ItemStack(item), NO_FILES)).isNull();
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
