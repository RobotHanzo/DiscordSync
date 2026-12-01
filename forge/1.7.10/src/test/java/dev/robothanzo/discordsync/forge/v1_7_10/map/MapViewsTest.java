package dev.robothanzo.discordsync.forge.v1_7_10.map;

import net.minecraft.world.storage.MapData;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/** The parts of the picture overlay that do not need a running server. */
class MapViewsTest {

    private static byte[] randomPicture(long seed) {
        byte[] pixels = new byte[128 * 128];
        new Random(seed).nextBytes(pixels);
        return pixels;
    }

    @Test
    void theColumnsRebuildThePictureThroughTheGamesOwnMapUpdateCode() {
        byte[] picture = randomPicture(7);
        MapData clientSide = new MapData("map_" + MapViews.FIRST_VIEW_ID);

        for (byte[] packet : MapViews.columns(picture)) {
            clientSide.updateMPMapData(packet); // exactly what the client runs on receiving an S34PacketMaps
        }

        assertThat(clientSide.colors).isEqualTo(picture);
    }

    @Test
    void thereIsOneColumnPerXWithTheUpdateHeaderVanillaUses() {
        List<byte[]> columns = MapViews.columns(randomPicture(1));

        assertThat(columns).hasSize(128);
        for (int x = 0; x < 128; x++) {
            byte[] packet = columns.get(x);
            assertThat(packet).hasSize(3 + 128);
            assertThat(packet[0]).as("0 is the pixel update type").isZero();
            assertThat(packet[1] & 0xFF).isEqualTo(x);
            assertThat(packet[2]).as("starting at the top row").isZero();
        }
    }

    @Test
    void theViewIdsStayAboveEveryRealMapAndInsideAShort() {
        assertThat(MapViews.FIRST_VIEW_ID).as("real maps count up from 0 and rarely pass a few thousand")
            .isGreaterThan(30000);
        assertThat(MapViews.FIRST_VIEW_ID + MapViews.VIEW_IDS - 1).isLessThanOrEqualTo(Short.MAX_VALUE);
    }

    @Test
    void theHotbarStartsAtTheContainerSlotVanillaUses() {
        assertThat(MapViews.HOTBAR_FIRST_SLOT).isEqualTo(36);
    }
}
