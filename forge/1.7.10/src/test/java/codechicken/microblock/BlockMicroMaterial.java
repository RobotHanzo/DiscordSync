package codechicken.microblock;

import net.minecraft.block.Block;

/** Stands in for ForgeMultipart's block material, which tells the block and meta it is made of. */
public class BlockMicroMaterial {
    private final Block block;
    private final int meta;

    public BlockMicroMaterial(Block block, int meta) {
        this.block = block;
        this.meta = meta;
    }

    public Block block() {
        return block;
    }

    public int meta() {
        return meta;
    }
}
