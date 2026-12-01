package gregtech.api.interfaces;

import net.minecraft.util.IIcon;

/** A stand-in for GregTech's icon container interface, which a unit test does not have. */
public interface IIconContainer {
    IIcon getIcon();

    IIcon getOverlayIcon();
}
