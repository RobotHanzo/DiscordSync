package tconstruct.library.tools;

import net.minecraft.item.Item;

/** A stand-in for Tinkers' Construct's tool base class: just the public methods the icon code asks it. */
public abstract class ToolCore extends Item {

    public abstract String getDefaultFolder();

    public String getDefaultTexturePath() {
        return "tinker:" + getDefaultFolder();
    }

    public int getPartAmount() {
        return 3;
    }

    public abstract String getIconSuffix(int part);
}
