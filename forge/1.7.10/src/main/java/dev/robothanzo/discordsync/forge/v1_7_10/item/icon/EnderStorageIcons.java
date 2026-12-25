package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.core.item.IconSpec.Box;
import dev.robothanzo.discordsync.core.item.IconSpec.Layer;
import net.minecraft.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

import static dev.robothanzo.discordsync.forge.v1_7_10.item.icon.ChestModel.rect;
import static dev.robothanzo.discordsync.forge.v1_7_10.item.icon.ChestModel.textured;

/**
 * EnderStorage's Ender Chest, Ender Tank and Ender Pouch drawn from the mod's own textures.
 *
 * <p>The chest and the tank are drawn by the client's renderer from a model; the block only names obsidian, for its
 * particles, so the usual guess from names is a plain obsidian cube. The boxes here are those of the mod's models
 * (GTNH's EnderStorage 1.8.9: {@code ModelEnderChest}, {@code EnderTankRenderer} with {@code models/endertank.obj}), in
 * the position the inventory shows them: front on the left. The pouch is a flat picture of four tiles of one sheet.
 *
 * <p>All three carry their three dye colours in the low 12 bits of the damage value, and an {@code owner} in their NBT
 * once made personal. What a tank holds is not drawn.
 *
 * <p>No compile-time or reflective link to the mod is needed: only the item's damage value and NBT are read.
 */
final class EnderStorageIcons {

    static final String CHEST_AND_TANK = "EnderStorage:enderChest";
    static final String POUCH = "EnderStorage:enderPouch";

    private static final String CHEST_SHEET = "enderstorage:enderchest";
    private static final String TANK_SHEET = "enderstorage:endertank";
    private static final String BUTTON_SHEET = "enderstorage:buttons";
    private static final String POUCH_SHEET = "enderstorage:enderpouch";

    private EnderStorageIcons() {
    }

    static boolean is(String registry) {
        return CHEST_AND_TANK.equals(registry) || POUCH.equals(registry);
    }

    /** The picture of an EnderStorage stack, or {@code null} for a damage value the mod has no block for. */
    static IconSpec resolve(String registry, ItemStack stack) {
        int damage = stack.getItemDamage();
        int frequency = damage & 0xFFF;
        // As the mod reads it: no tag means public, and so does the owner "global" but no other value.
        boolean owned = stack.hasTagCompound() && !"global".equals(stack.getTagCompound().getString("owner"));
        if (POUCH.equals(registry)) {
            return pouch(frequency, owned);
        }
        switch (damage >> 12) {
            case 0:
                return chest(frequency, owned);
            case 1:
                return tank(frequency, owned);
            default:
                return null;
        }
    }

    /** The dye colour (0 white to 15 black) of one of the three buttons of a frequency. */
    static int colour(int frequency, int button) {
        return frequency >> (8 - 4 * button) & 0xF;
    }

    // ------------------------------------------------------------------ chest

    static IconSpec chest(int frequency, boolean owned) {
        // The game's chest model; a personal chest has a diamond latch, unwrapped next to the gold one.
        List<Box> boxes = ChestModel.boxes(CHEST_SHEET, owned ? 5 : 0);
        for (int i = 0; i < 3; i++) {
            double x = 0.25 + 0.1875 * i;
            boxes.add(button(Box.of(x, 0.875, 0.375, x + 0.125, 0.9375, 0.625), colour(frequency, i),
                rect(3, 2, 5, 6), rect(3, 6, 5, 7), rect(5, 2, 6, 6)));
        }
        return IconSpec.model(boxes);
    }

    // ------------------------------------------------------------------ tank

    static IconSpec tank(int frequency, boolean owned) {
        List<Box> boxes = new ArrayList<Box>();
        double[] slabTop = rect(28, 31, 1, 59);
        double[] slabSide = rect(28, 59, 1, 64);
        boxes.add(textured(Box.of(0.1515, 0.0053, 0.1515, 0.8485, 0.1201, 0.8485), TANK_SHEET, 64,
            slabTop, slabSide, slabSide));
        boxes.add(textured(Box.of(0.1516, 0.7507, 0.1484, 0.8484, 0.8651, 0.8516), TANK_SHEET, 64,
            slabTop, slabSide, slabSide));
        double[] capSide = rect(52, 60, 30, 64);
        boxes.add(textured(Box.of(0.2043, 0.8435, 0.2092, 0.7913, 0.916, 0.7962), TANK_SHEET, 64,
            rect(52, 39, 30, 60), capSide, capSide));

        double[] end = rect(61.8, 53.5, 55.3, 60);
        double[] rod = rect(63, 1, 60, 25);
        for (double x : new double[] {0.1767, 0.7605}) {
            for (double z : new double[] {0.1751, 0.7621}) {
                boxes.add(textured(Box.of(x, 0.0241, z, x + 0.0628, 0.7984, z + 0.0628), TANK_SHEET, 64,
                    end, rod, rod));
            }
        }
        double[] glass = rect(59, 1, 36, 25);
        boxes.add(textured(Box.of(0.2066, 0.0354, 0.2066, 0.7934, 0.7868, 0.7934), TANK_SHEET, 64,
            end, glass, glass));

        // The frame of the valve and the pin in its middle.
        double[] frameSide = rect(3, 14, 13, 17);
        boxes.add(textured(Box.of(0.351, 0.268, 0.765, 0.649, 0.558, 0.82), TANK_SHEET, 64,
            frameSide, rect(13, 2, 3, 12), frameSide));
        double[] pinSide = rect(13, 2, 16, 5);
        boxes.add(textured(Box.of(0.458, 0.372, 0.82, 0.542, 0.454, 0.891), TANK_SHEET, 64,
            pinSide, rect(9, 6, 7, 8), pinSide));
        // The valve wheel, an octagon: a tall middle and a shorter piece either side of it.
        boxes.add(wheel(0.393, 0.269, 0.607, 0.564, owned));
        boxes.add(wheel(0.348, 0.312, 0.393, 0.521, owned));
        boxes.add(wheel(0.607, 0.312, 0.652, 0.521, owned));

        for (int i = 0; i < 3; i++) {
            double x = 0.6125 - 0.15 * i;
            boxes.add(button(Box.of(x, 0.91, 0.425, x + 0.075, 0.9475, 0.575), colour(frequency, i),
                rect(5, 2, 3, 6), rect(5, 6, 3, 7), rect(2, 2, 3, 6)));
        }
        return IconSpec.model(boxes);
    }

    /**
     * A piece of the valve wheel. Its front shows the matching piece of the one picture the whole wheel carries, which
     * lies 13 pixels further down (a blue one) for a personal tank.
     */
    private static Box wheel(double x0, double y0, double x1, double y1, boolean owned) {
        double down = owned ? 13 : 0;
        double[] side = rect(32, 2 + down, 35, 11 + down);
        double[] front = rect(wheelU(x0), wheelV(y1) + down, wheelU(x1), wheelV(y0) + down);
        return textured(Box.of(x0, y0, 0.876, x1, y1, 0.914), TANK_SHEET, 64, side, front, side);
    }

    private static double wheelU(double x) {
        return 30 + (x - 0.348) / (0.652 - 0.348) * (21.16 - 30);
    }

    private static double wheelV(double y) {
        return 10.89 + (y - 0.269) / (0.564 - 0.269) * (2.05 - 10.89);
    }

    // ------------------------------------------------------------------ pouch

    static IconSpec pouch(int frequency, boolean owned) {
        // Row 0 holds the bag (third tile: personal), rows 1 to 3 the three patches in each colour.
        return IconSpec.sprite(
            Layer.tile(16, 16, owned ? 2 : 0, POUCH_SHEET),
            Layer.tile(16, 16, 16 + colour(frequency, 0), POUCH_SHEET),
            Layer.tile(16, 16, 32 + colour(frequency, 1), POUCH_SHEET),
            Layer.tile(16, 16, 48 + colour(frequency, 2), POUCH_SHEET));
    }

    // ------------------------------------------------------------------ helpers

    /** A wool button: the rectangles are those of white on the 32x32 sheet, where each colour is an 8x8 cell. */
    private static Box button(Box shape, int colour, double[] top, double[] left, double[] right) {
        int dx = 8 * (colour % 4);
        int dy = 8 * (colour / 4);
        return textured(shape, BUTTON_SHEET, 32, moved(top, dx, dy), moved(left, dx, dy), moved(right, dx, dy));
    }

    private static double[] moved(double[] rect, double dx, double dy) {
        return rect(rect[0] + dx, rect[1] + dy, rect[2] + dx, rect[3] + dy);
    }
}
