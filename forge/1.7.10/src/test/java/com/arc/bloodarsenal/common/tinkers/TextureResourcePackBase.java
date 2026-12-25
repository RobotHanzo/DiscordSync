package com.arc.bloodarsenal.common.tinkers;

import java.awt.image.BufferedImage;
import java.awt.image.DirectColorModel;

/** A stand-in for the base of Blood Arsenal's client-side texture painters. */
public abstract class TextureResourcePackBase {
    protected static DirectColorModel rgb;

    static {
        rgb = new DirectColorModel(32, 0xFF0000, 0xFF00, 0xFF, 0xFF000000);
    }

    protected final String name;
    /** The real one keeps the pack it reads through, a type a server does not have. */
    protected net.minecraft.client.resources.IResourcePack delegate;

    protected TextureResourcePackBase(String name) {
        this.name = name.toLowerCase();
    }

    public abstract BufferedImage modifyImage(BufferedImage image);

    public int brightness(int pixel) {
        return (rgb.getRed(pixel) + rgb.getGreen(pixel) + rgb.getBlue(pixel)) / 3;
    }
}
