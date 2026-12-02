package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import net.minecraft.item.ItemStack;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Steve's Carts registers inventory sprites for modules and upgrades from their untranslated registry names. */
final class StevesCartsIcons {
    private static final String KEY_PREFIX = "item.SC2:";
    private static final List<String> HOMES = ModTextures.homes("StevesCarts");

    private StevesCartsIcons() {
    }

    static IconSpec resolve(String registry, ItemStack stack, List<ModTextures.Root> roots) {
        boolean upgrade = registry.equals("StevesCarts:upgrade");
        if (!upgrade && !registry.equals("StevesCarts:CartModule")) {
            return null;
        }
        String key = stack.getUnlocalizedName();
        if (key == null || !key.startsWith(KEY_PREFIX)) {
            return null;
        }
        String name = key.substring(KEY_PREFIX.length());
        if (upgrade) {
            name = name.replace("_upgrade", "");
        } else if (name.equals("unknownmodule")) {
            name = "unknown";
        }
        String icon = "stevescarts:" + name + "_icon";
        Set<String> candidates = new LinkedHashSet<String>();
        if (upgrade) {
            candidates.addAll(Arrays.asList(IconReplay.candidates("blocks", icon, HOMES, roots)));
        }
        candidates.addAll(Arrays.asList(IconReplay.candidates("items", icon, HOMES, roots)));
        return IconSpec.sprite(IconSpec.Layer.of(candidates.toArray(new String[0])));
    }
}
