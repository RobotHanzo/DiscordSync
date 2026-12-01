package dev.robothanzo.discordsync.core.image;

/**
 * The colors a Minecraft map can show. A map pixel is one byte: {@code baseColorId * 4 + shade}, where the shade
 * darkens or lightens the base color. Id 0 is "transparent" (the map's blank background shows through).
 *
 * <p>Which base colors exist differs between Minecraft versions (1.7.10 has 36, later versions add more), so each
 * platform builds its palette from the game's own color table; the shading rule has been the same since maps
 * got colors.
 */
public final class MapPalette {

    /** Brightness (out of 255) of shade 0, 1, 2 and 3. */
    private static final int[] SHADES = {180, 220, 255, 135};

    private final int[] rgb = new int[256];
    private final boolean[] usable = new boolean[256];
    private final int[] indices;

    private MapPalette(int[] baseRgb) {
        int count = 0;
        for (int id = 1; id < baseRgb.length && id * 4 + 3 < 256; id++) {
            if (baseRgb[id] < 0) {
                continue; // no such base color in this version
            }
            for (int shade = 0; shade < 4; shade++) {
                int index = id * 4 + shade;
                int r = (baseRgb[id] >> 16 & 0xFF) * SHADES[shade] / 255;
                int g = (baseRgb[id] >> 8 & 0xFF) * SHADES[shade] / 255;
                int b = (baseRgb[id] & 0xFF) * SHADES[shade] / 255;
                rgb[index] = r << 16 | g << 8 | b;
                usable[index] = true;
                count++;
            }
        }
        if (count == 0) {
            throw new IllegalArgumentException("a map palette needs at least one color");
        }
        indices = new int[count];
        int next = 0;
        for (int i = 0; i < 256; i++) {
            if (usable[i]) {
                indices[next++] = i;
            }
        }
    }

    /**
     * @param baseRgb the {@code 0xRRGGBB} of every base color id, with a negative value for ids that do not exist;
     *                entry 0 is the transparent color and is ignored
     */
    public static MapPalette fromBaseColors(int[] baseRgb) {
        return new MapPalette(baseRgb.clone());
    }

    /** How many distinct map colors there are (4 per base color). */
    public int size() {
        return indices.length;
    }

    /** The map byte value (0-255) of the color closest to the given one. */
    public int nearest(int r, int g, int b) {
        int best = indices[0];
        long bestDistance = Long.MAX_VALUE;
        for (int index : indices) {
            int color = rgb[index];
            int dr = r - (color >> 16 & 0xFF);
            int dg = g - (color >> 8 & 0xFF);
            int db = b - (color & 0xFF);
            // "Redmean" weighting: much closer to what an eye sees than plain RGB distance, and still cheap.
            int redMean = (r + (color >> 16 & 0xFF)) / 2;
            long distance = ((512 + redMean) * dr * dr >> 8) + 4L * dg * dg + ((767 - redMean) * db * db >> 8);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = index;
            }
        }
        return best;
    }

    /** The {@code 0xRRGGBB} a map byte value is drawn with, or {@code -1} for transparent or unknown values. */
    public int rgb(int mapValue) {
        int index = mapValue & 0xFF;
        return usable[index] ? rgb[index] : -1;
    }

    public boolean isUsable(int mapValue) {
        return usable[mapValue & 0xFF];
    }
}
