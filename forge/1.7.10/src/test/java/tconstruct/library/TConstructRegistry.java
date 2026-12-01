package tconstruct.library;

import tconstruct.library.tools.ToolMaterial;

/** A stand-in for Tinkers' Construct's registry: material 2 is iron, 12 is "Pig Iron", others are unknown. */
public final class TConstructRegistry {

    private TConstructRegistry() {
    }

    public static ToolMaterial getMaterial(int id) {
        return id == 2 ? new ToolMaterial("Iron") : (id == 12 ? new ToolMaterial("Pig Iron") : null);
    }
}
