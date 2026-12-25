package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.assets.AssetSource;
import dev.robothanzo.discordsync.core.image.ImageCodec;
import dev.robothanzo.discordsync.core.item.ClassicItemRenderer;
import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.core.item.ItemRenderOptions;
import dev.robothanzo.discordsync.core.item.ItemSnapshot;
import dev.robothanzo.discordsync.core.item.RenderedImage;
import dev.robothanzo.discordsync.core.render.TextureLibrary;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** EnderStorage's chest, tank and pouch: which of them a stack is, its dyes and owner, and the drawing. */
class EnderStorageIconsTest {

    private static final int CHEST = 0x0000;
    private static final int TANK = 0x1000;

    private static ItemStack stack(int damage) {
        return new ItemStack(new Item(), 1, damage);
    }

    private static ItemStack ownedBy(int damage, String owner) {
        ItemStack stack = stack(damage);
        NBTTagCompound tag = new NBTTagCompound();
        if (owner != null) {
            tag.setString("owner", owner);
        }
        stack.setTagCompound(tag);
        return stack;
    }

    private static String resolved(String registry, ItemStack stack) {
        return String.valueOf(EnderStorageIcons.resolve(registry, stack));
    }

    @Test
    void theLowTwelveBitsAreTheThreeDyes() {
        assertThat(EnderStorageIcons.colour(0x123, 0)).isEqualTo(1);
        assertThat(EnderStorageIcons.colour(0x123, 1)).isEqualTo(2);
        assertThat(EnderStorageIcons.colour(0x123, 2)).isEqualTo(3);
    }

    @Test
    void theRestOfTheDamageValueSaysChestOrTank() {
        String chest = resolved(EnderStorageIcons.CHEST_AND_TANK, stack(CHEST | 0x5A9));
        String tank = resolved(EnderStorageIcons.CHEST_AND_TANK, stack(TANK | 0x5A9));

        assertThat(chest).isEqualTo(EnderStorageIcons.chest(0x5A9, false).toString()).isNotEqualTo(tank);
        assertThat(tank).isEqualTo(EnderStorageIcons.tank(0x5A9, false).toString());
        assertThat(EnderStorageIcons.resolve(EnderStorageIcons.CHEST_AND_TANK, stack(0x2000))).isNull();
    }

    @Test
    void thePouchIsAPictureOfItsBagAndPatches() {
        IconSpec pouch = EnderStorageIcons.resolve(EnderStorageIcons.POUCH, stack(0x5A9));

        assertThat(pouch.kind()).isEqualTo(IconSpec.Kind.SPRITE);
        assertThat(pouch.faces().get(0)).extracting(IconSpec.Layer::tile).containsExactly(0, 16 + 5, 32 + 10, 48 + 9);
        assertThat(EnderStorageIcons.resolve(EnderStorageIcons.POUCH, ownedBy(0, "Notch")).faces().get(0).get(0).tile())
            .isEqualTo(2);
    }

    @Test
    void aStackIsPersonalUnlessItsOwnerIsGlobalOrItHasNoTag() {
        String registry = EnderStorageIcons.CHEST_AND_TANK;
        String open = EnderStorageIcons.chest(0, false).toString();
        String personal = EnderStorageIcons.chest(0, true).toString();

        assertThat(personal).isNotEqualTo(open);
        assertThat(resolved(registry, stack(CHEST))).isEqualTo(open);
        assertThat(resolved(registry, ownedBy(CHEST, "global"))).isEqualTo(open);
        assertThat(resolved(registry, ownedBy(CHEST, "Notch"))).isEqualTo(personal);
        // the mod reads the missing owner of a renamed stack as an empty name, which is not "global"
        assertThat(resolved(registry, ownedBy(CHEST, null))).isEqualTo(personal);
        assertThat(EnderStorageIcons.tank(0, true).toString())
            .isNotEqualTo(EnderStorageIcons.tank(0, false).toString());
    }

    @Test
    void theButtonsOfTheChestAndTankShowTheirDyes() throws IOException {
        // red, green and blue carry the dye colour of a cell of the button sheet; the other sheets are black
        Pack pack = new Pack().font().buttons()
            .solid("enderstorage:enderchest", 64, 0xFF000000)
            .solid("enderstorage:endertank", 64, 0xFF000000);

        assertThat(dyesSeen(EnderStorageIcons.chest(0x5A9, false), pack)).containsExactlyInAnyOrder(5, 10, 9);
        assertThat(dyesSeen(EnderStorageIcons.tank(0x5A9, false), pack)).containsExactlyInAnyOrder(5, 10, 9);
    }

    @Test
    void thePouchIsDrawnFromTheTilesOfItsSheet() throws IOException {
        int[] sheet = new int[256 * 256];
        Arrays.fill(sheet, 0, 16 * 16 * 16, 0); // clear but for the tiles below
        for (int y = 0; y < 16; y++) {
            Arrays.fill(sheet, y * 256, y * 256 + 16, 0xFF112233); // tile 0, the public bag
        }
        Pack pack = new Pack().font().texture("enderstorage:enderpouch", sheet, 256);

        assertThat(render(EnderStorageIcons.pouch(0, false), pack).argb()).containsOnly(0xFF112233);
    }

    /** The dye colours whose button shows fully lit somewhere in the picture, which is the top of a button. */
    private static Set<Integer> dyesSeen(IconSpec icon, AssetSource pack) throws IOException {
        Set<Integer> seen = new HashSet<Integer>();
        for (int pixel : render(icon, pack).argb()) {
            if (pixel >>> 24 == 0xFF && (pixel & 0xFFFF) == 0xC864 && (pixel >> 16 & 0xF) == 0) {
                seen.add(pixel >> 20 & 0xF);
            }
        }
        return seen;
    }

    private static ImageCodec.Pixels render(IconSpec icon, AssetSource pack) throws IOException {
        ItemSnapshot item = ItemSnapshot.builder(EnderStorageIcons.CHEST_AND_TANK, "Ender Chest").icon(icon).build();
        List<RenderedImage> images = new ClassicItemRenderer()
            .render(item, new TextureLibrary(pack), new ItemRenderOptions(true, false, false, true, 4, 1));
        assertThat(images).hasSize(1);
        return ImageCodec.decode(images.get(0).png(), 0, 100_000_000);
    }

    private static final class Pack implements AssetSource {
        private final Map<String, byte[]> files = new HashMap<String, byte[]>();

        Pack texture(String location, int[] pixels, int size) throws IOException {
            files.put(TextureLibrary.pathOf(location), ImageCodec.encodePng(pixels, size, size));
            return this;
        }

        Pack solid(String location, int size, int argb) throws IOException {
            int[] pixels = new int[size * size];
            Arrays.fill(pixels, argb);
            return texture(location, pixels, size);
        }

        /** The 32x32 sheet of 8x8 cells, one for each dye: red is sixteen times the dye, green 200, blue 100. */
        Pack buttons() throws IOException {
            int[] pixels = new int[32 * 32];
            for (int y = 0; y < 32; y++) {
                for (int x = 0; x < 32; x++) {
                    int dye = y / 8 * 4 + x / 8;
                    pixels[y * 32 + x] = 0xFF000000 | dye << 20 | 0xC864;
                }
            }
            return texture("enderstorage:buttons", pixels, 32);
        }

        /** The renderer always loads the font, even for an icon alone. */
        Pack font() throws IOException {
            int[] sheet = new int[128 * 128];
            for (int c = 33; c < 127; c++) {
                for (int y = 0; y < 7; y++) {
                    for (int x = 0; x < 5; x++) {
                        sheet[(c / 16 * 8 + y) * 128 + c % 16 * 8 + x] = 0xFFFFFFFF;
                    }
                }
            }
            return texture("minecraft:font/ascii", sheet, 128);
        }

        @Override
        public Optional<byte[]> read(String path) {
            return Optional.ofNullable(files.get(path));
        }
    }
}
