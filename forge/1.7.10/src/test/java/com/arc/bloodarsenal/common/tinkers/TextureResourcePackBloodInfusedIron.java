package com.arc.bloodarsenal.common.tinkers;

import java.awt.image.BufferedImage;

/** A stand-in painter: every pixel turns into its brightness in red. */
public class TextureResourcePackBloodInfusedIron extends TextureResourcePackBase {
    public TextureResourcePackBloodInfusedIron(String name) {
        super(name);
    }

    @Override
    public BufferedImage modifyImage(BufferedImage image) {
        BufferedImage out = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < image.getWidth(); x++) {
            for (int y = 0; y < image.getHeight(); y++) {
                int pixel = image.getRGB(x, y);
                out.setRGB(x, y, (pixel & 0xFF000000) | red(brightness(pixel)));
            }
        }
        return out;
    }

    private int red(int amount) {
        return amount << 16;
    }
}
