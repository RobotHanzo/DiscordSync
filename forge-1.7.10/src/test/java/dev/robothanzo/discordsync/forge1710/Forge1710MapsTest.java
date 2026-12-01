package dev.robothanzo.discordsync.forge1710;

import dev.robothanzo.discordsync.core.image.MapPalette;
import net.minecraft.block.material.MapColor;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs against the real 1.7.10 {@code MapColor} table. */
class Forge1710MapsTest {

    private static final MapPalette PALETTE = Forge1710Maps.paletteOf(MapColor.mapColorArray);

    @Test
    void thePaletteHasFourShadesOfEveryRealBaseColor() {
        int baseColors = 0;
        for (int id = 1; id < MapColor.mapColorArray.length; id++) {
            if (MapColor.mapColorArray[id] != null) {
                baseColors++;
            }
        }

        assertThat(baseColors).as("1.7.10 defines base colors 1 to 35").isEqualTo(35);
        assertThat(PALETTE.size()).isEqualTo(baseColors * 4);
    }

    @Test
    void shadesFollowTheClientsFormulaForTheRealColors() {
        // grass is 0x7FB238; the client multiplies by 180, 220, 255 and 135 out of 255.
        int grass = MapColor.grassColor.colorValue;
        assertThat(grass).isEqualTo(0x7FB238);
        int index = MapColor.grassColor.colorIndex * 4;

        assertThat(PALETTE.rgb(index + 2)).isEqualTo(grass);
        assertThat(PALETTE.rgb(index + 0) >> 16 & 0xFF).isEqualTo(0x7F * 180 / 255);
        assertThat(PALETTE.rgb(index + 1) >> 8 & 0xFF).isEqualTo(0xB2 * 220 / 255);
        assertThat(PALETTE.rgb(index + 3) & 0xFF).isEqualTo(0x38 * 135 / 255);
    }

    @Test
    void transparentAndUnusedSlotsAreNotUsable() {
        for (int shade = 0; shade < 4; shade++) {
            assertThat(PALETTE.isUsable(MapColor.airColor.colorIndex * 4 + shade)).isFalse();
        }
        assertThat(PALETTE.isUsable(36 * 4)).as("slot 36 is empty in 1.7.10").isFalse();
        assertThat(PALETTE.isUsable(63 * 4 + 3)).isFalse();
    }

    @Test
    void aGameColorMapsBackToItself() {
        int expected = MapColor.diamondColor.colorIndex * 4 + 2;

        assertThat(PALETTE.nearest(MapColor.diamondColor.colorValue >> 16 & 0xFF,
            MapColor.diamondColor.colorValue >> 8 & 0xFF, MapColor.diamondColor.colorValue & 0xFF)).isEqualTo(expected);
    }

    @Test
    void theMapIdLimitStaysFarBelowTheShortOverflow() {
        assertThat(Forge1710Maps.MAX_MAP_ID).isLessThan(Short.MAX_VALUE);
        assertThat(Forge1710Maps.NO_DIMENSION).as("no real dimension may match").isEqualTo(Integer.MIN_VALUE);
    }
}
