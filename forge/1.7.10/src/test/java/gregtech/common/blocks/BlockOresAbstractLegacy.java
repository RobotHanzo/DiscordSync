package gregtech.common.blocks;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;

/** Stands in for GregTech's old ore block, which the facade icon code recognises by its class name. */
public abstract class BlockOresAbstractLegacy extends Block {
    protected BlockOresAbstractLegacy() {
        super(Material.rock);
    }
}
