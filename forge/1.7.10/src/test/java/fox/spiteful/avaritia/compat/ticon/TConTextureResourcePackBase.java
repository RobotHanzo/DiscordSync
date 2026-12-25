package fox.spiteful.avaritia.compat.ticon;

import java.awt.image.BufferedImage;

/** A stand-in for the base of Avaritia's client-side texture painters. */
public abstract class TConTextureResourcePackBase {
    protected final String name;
    private int[] colourarray = new int[4];

    protected TConTextureResourcePackBase(String name) {
        this.name = name;
    }

    public abstract BufferedImage modifyImage(BufferedImage image);

    protected int colour(int alpha, int rgb) {
        colourarray[0] = alpha;
        colourarray[1] = rgb;
        return colourarray[0] << 24 | colourarray[1];
    }
}
