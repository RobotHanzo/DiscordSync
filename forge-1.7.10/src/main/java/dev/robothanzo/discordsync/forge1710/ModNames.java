package dev.robothanzo.discordsync.forge1710;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.ModContainer;
import dev.robothanzo.discordsync.core.text.TextUtil;

/** Which mod an item or block belongs to, from its registry name ({@code modid:name}). */
final class ModNames {

    private ModNames() {
    }

    /** The namespace of a registry name: {@code thermalfoundation} for {@code thermalfoundation:material}. */
    static String namespace(String registryName) {
        int colon = registryName.indexOf(':');
        return colon < 0 ? "minecraft" : registryName.substring(0, colon);
    }

    /** The registry name without its namespace. */
    static String path(String registryName) {
        int colon = registryName.indexOf(':');
        return colon < 0 ? registryName : registryName.substring(colon + 1);
    }

    /**
     * The mod's display name ({@code Thermal Foundation}), the mod id when the mod has no name, or an empty string for
     * vanilla items.
     */
    static String displayName(String registryName) {
        String namespace = namespace(registryName);
        if (namespace.equals("minecraft")) {
            return "";
        }
        try {
            ModContainer mod = Loader.instance().getIndexedModList().get(namespace);
            if (mod != null && mod.getName() != null && !mod.getName().trim().isEmpty()) {
                return TextUtil.stripFormatting(mod.getName()).trim();
            }
        } catch (RuntimeException ignored) {
            // the mod list is not ready; fall back to the id
        }
        return namespace;
    }
}
