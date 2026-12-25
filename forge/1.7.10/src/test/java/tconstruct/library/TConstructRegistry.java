package tconstruct.library;

import tconstruct.library.tools.BowstringMaterial;
import tconstruct.library.tools.CustomMaterial;
import tconstruct.library.tools.ToolMaterial;

/** A stand-in for Tinkers' Construct's registry: material 2 is iron, 12 is "Pig Iron", others are unknown. */
public final class TConstructRegistry {

    private TConstructRegistry() {
    }

    public static ToolMaterial getMaterial(int id) {
        return id == 2 ? new ToolMaterial("Iron", 0xD8D8D8) : (id == 12 ? new ToolMaterial("Pig Iron", 0xF0A8A4) : null);
    }

    /** Bowstring 0 is string; there are no other custom materials. */
    public static CustomMaterial getCustomMaterial(int id, Class<? extends CustomMaterial> type) {
        return id == 0 && type == BowstringMaterial.class ? new BowstringMaterial(0xEEEEEE) : null;
    }
}
