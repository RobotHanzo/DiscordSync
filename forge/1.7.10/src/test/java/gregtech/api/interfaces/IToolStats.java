package gregtech.api.interfaces;

import net.minecraft.item.ItemStack;

/** The two tool-part queries used by GregTech's inventory renderer. */
public interface IToolStats {
    IIconContainer getIcon(boolean head, ItemStack stack);

    short[] getRGBa(boolean head, ItemStack stack);
}
