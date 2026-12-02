package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import dev.robothanzo.discordsync.core.item.IconSpec;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs a mod's own icon code the way a client does. A unit test has no FML to remove the client-only methods, so the
 * test classes carry the marker mods put on them and are judged by the pictures they end up with.
 */
class IconReplayTest {

    private static final List<String> HOMES = Collections.singletonList("gemmod");
    private static final List<ModTextures.Root> NO_FILES = Collections.emptyList();

    /** One texture per sub-type, chosen by the damage value: the classic way of registering a mod's items. */
    public static class Gems extends Item {
        private IIcon[] icons;

        @Override
        @SideOnly(Side.CLIENT)
        public void registerIcons(IIconRegister register) {
            icons = new IIcon[4];
            for (int i = 0; i < icons.length; i++) {
                icons[i] = register.registerIcon("gemmod:gem_" + i);
            }
        }

        @Override
        @SideOnly(Side.CLIENT)
        public IIcon getIconFromDamage(int damage) {
            return icons[damage % icons.length];
        }
    }

    public static class BlockAtlasGems extends Gems {
        @Override
        @SideOnly(Side.CLIENT)
        public int getSpriteNumber() {
            return 0;
        }
    }

    /** Two passes: a tinted base and an untinted overlay on top. */
    public static class Dye extends Item {
        private IIcon base;
        private IIcon overlay;

        @Override
        @SideOnly(Side.CLIENT)
        public void registerIcons(IIconRegister register) {
            base = register.registerIcon("gemmod:dye");
            overlay = register.registerIcon("gemmod:dye_overlay");
        }

        @Override
        @SideOnly(Side.CLIENT)
        public boolean requiresMultipleRenderPasses() {
            return true;
        }

        @Override
        @SideOnly(Side.CLIENT)
        public IIcon getIcon(ItemStack stack, int pass) {
            return pass == 0 ? base : overlay;
        }

        @Override
        @SideOnly(Side.CLIENT)
        public int getColorFromItemStack(ItemStack stack, int pass) {
            return pass == 0 ? 0x30A0FF : 0xFFFFFF;
        }
    }

    /** A block that shows a different picture on its top than on its sides, and one more for sub-type 1. */
    public static class Machine extends Block {
        private IIcon top;
        private IIcon side;
        private IIcon special;

        public Machine() {
            super(Material.rock);
        }

        @Override
        @SideOnly(Side.CLIENT)
        public void registerBlockIcons(IIconRegister register) {
            top = register.registerIcon("gemmod:machine_top");
            side = register.registerIcon("gemmod:machine_side");
            special = register.registerIcon("gemmod:machine_special");
        }

        @Override
        @SideOnly(Side.CLIENT)
        public IIcon getIcon(int face, int meta) {
            return face == 1 ? top : (meta == 1 ? special : side);
        }
    }

    private static String first(IconSpec.Layer layer) {
        return layer.candidates().get(0);
    }

    @Test
    void eachSubTypeGetsTheTextureItsModGivesIt() {
        Gems item = new Gems();

        IconSpec third = IconReplay.item(item, new ItemStack(item, 1, 2), HOMES, NO_FILES);
        IconSpec other = IconReplay.item(item, new ItemStack(item, 1, 3), HOMES, NO_FILES);

        assertThat(third.kind()).isEqualTo(IconSpec.Kind.SPRITE);
        assertThat(first(third.faces().get(0).get(0))).isEqualTo("gemmod:items/gem_2");
        assertThat(first(other.faces().get(0).get(0))).isEqualTo("gemmod:items/gem_3");
    }

    @Test
    void anItemCanRegisterItsTexturesInTheBlockAtlas() {
        BlockAtlasGems item = new BlockAtlasGems();
        IconSpec spec = IconReplay.item(item, new ItemStack(item, 1, 2), HOMES, NO_FILES);

        assertThat(first(spec.faces().get(0).get(0))).isEqualTo("gemmod:blocks/gem_2");
    }

    @Test
    void aMultiPassItemKeepsItsLayersAndTints() {
        Dye item = new Dye();

        IconSpec spec = IconReplay.item(item, new ItemStack(item), HOMES, NO_FILES);

        List<IconSpec.Layer> layers = spec.faces().get(0);
        assertThat(layers).hasSize(2);
        assertThat(first(layers.get(0))).isEqualTo("gemmod:items/dye");
        assertThat(layers.get(0).tint()).isEqualTo(0x30A0FF);
        assertThat(first(layers.get(1))).isEqualTo("gemmod:items/dye_overlay");
        assertThat(layers.get(1).tint()).as("white means untinted").isLessThan(0);
    }

    @Test
    void aBlockShowsItsOwnPicturePerSideAndMeta() {
        Machine block = new Machine();

        IconSpec plain = IconReplay.block(block, 0, true, HOMES, NO_FILES);
        IconSpec special = IconReplay.block(block, 1, true, HOMES, NO_FILES);

        assertThat(plain.kind()).isEqualTo(IconSpec.Kind.CUBE);
        List<List<IconSpec.Layer>> faces = plain.faces();
        assertThat(first(faces.get(0).get(0))).as("top").isEqualTo("gemmod:blocks/machine_top");
        assertThat(first(faces.get(1).get(0))).as("left (south)").isEqualTo("gemmod:blocks/machine_side");
        assertThat(first(faces.get(2).get(0))).as("right (east)").isEqualTo("gemmod:blocks/machine_side");
        assertThat(first(special.faces().get(1).get(0))).isEqualTo("gemmod:blocks/machine_special");
    }

    @Test
    void aFlatBlockItemShowsWhatTheBlockShowsOnItsSide() {
        Machine block = new Machine();

        IconSpec spec = IconReplay.block(block, 1, false, HOMES, NO_FILES);

        assertThat(spec.kind()).isEqualTo(IconSpec.Kind.SPRITE);
        assertThat(first(spec.faces().get(0).get(0))).isEqualTo("gemmod:blocks/machine_special");
    }

    @Test
    void anIconNameWithoutADomainTriesTheModsOwn() {
        String[] names = IconReplay.candidates("items", "plain_name", Collections.singletonList("gemmod"), NO_FILES);

        assertThat(names).contains("minecraft:items/plain_name", "gemmod:items/plain_name");
    }

    @Test
    void aGregTechStyleNameWithAFallbackOffersBothInOrder() {
        String[] names = IconReplay.candidates("items", "gregtech:materialicons/X/dust|gregtech:materialicons/NONE/dust",
            Collections.singletonList("gregtech"), NO_FILES);

        assertThat(names).containsSubsequence("gregtech:items/materialicons/X/dust", "gregtech:items/materialicons/NONE/dust");
    }

    @Test
    void aClassThatCannotBeReplayedJustYieldsNothing() {
        Item vanilla = new Item(); // a class of the game itself has nothing to rebuild

        assertThat(IconReplay.item(vanilla, new ItemStack(vanilla), HOMES, NO_FILES)).isNull();
    }
}
