package bartworks.system.material;

import gregtech.api.interfaces.ITexture;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;

/**
 * Stands in for BartWorks' block of ores ({@code bw.blockores.01..04}), which the facade icon code recognises by its class
 * name. Like the real one it hands out, for each side, the stone it sits in first and the ore after it.
 */
public class BWMetaGeneratedOres extends Block {
    /** What {@link #getInventoryTextures} answers: six sides, each a list of textures; a test sets it. */
    public static ITexture[][] textures;

    public BWMetaGeneratedOres() {
        super(Material.rock);
    }

    public ITexture[][] getInventoryTextures(int meta) {
        if (meta < 0) {
            // what the real block's texture cache may do with a negative key: a test must not rely on it
            throw new ArrayIndexOutOfBoundsException(meta);
        }
        return textures;
    }
}
