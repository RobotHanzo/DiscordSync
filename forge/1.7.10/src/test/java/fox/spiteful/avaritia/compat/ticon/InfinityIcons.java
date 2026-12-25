package fox.spiteful.avaritia.compat.ticon;

import net.minecraft.client.Minecraft;

import java.awt.image.BufferedImage;

/** A stand-in painter that, like the real one, loads a second picture through the client and paints with it. */
public class InfinityIcons extends TConTextureResourcePackBase {
    protected BufferedImage infinityImage;

    public InfinityIcons() {
        super("avaritia_infinitymetal");
    }

    protected void loadInfinityImage() {
        if (infinityImage == null) {
            throw new IllegalStateException(String.valueOf(Minecraft.getMinecraft()));
        }
    }

    @Override
    public BufferedImage modifyImage(BufferedImage image) {
        loadInfinityImage();
        BufferedImage out = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < image.getWidth(); x++) {
            for (int y = 0; y < image.getHeight(); y++) {
                out.setRGB(x, y, colour(image.getRGB(x, y) >>> 24, infinityImage.getRGB(0, 0) & 0xFFFFFF));
            }
        }
        return out;
    }
}
