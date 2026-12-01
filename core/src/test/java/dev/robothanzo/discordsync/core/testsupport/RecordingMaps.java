package dev.robothanzo.discordsync.core.testsupport;

import dev.robothanzo.discordsync.core.image.MapPalette;
import dev.robothanzo.discordsync.core.platform.MapSupport;
import dev.robothanzo.discordsync.core.platform.PlatformPlayer;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** A {@link MapSupport} that records every map it is asked to give and hands out increasing map ids. */
public final class RecordingMaps implements MapSupport {

    public final List<byte[]> pixels = new CopyOnWriteArrayList<byte[]>();
    public final List<Integer> knownIds = new CopyOnWriteArrayList<Integer>();
    public final List<String> names = new CopyOnWriteArrayList<String>();
    public final List<String> descriptions = new CopyOnWriteArrayList<String>();
    public final List<String> recipients = new CopyOnWriteArrayList<String>();
    public volatile int nextId = 7;
    public volatile boolean refuse;

    /** Two base colors: red (ids 4-7) and green (ids 8-11). */
    @Override
    public MapPalette palette() {
        int[] base = new int[8];
        Arrays.fill(base, -1);
        base[1] = 0xFF0000;
        base[2] = 0x00FF00;
        return MapPalette.fromBaseColors(base);
    }

    @Override
    public int give(PlatformPlayer player, byte[] map, int knownMapId, String displayName, String description) {
        pixels.add(map);
        knownIds.add(knownMapId);
        names.add(displayName);
        descriptions.add(description);
        recipients.add(player.name());
        if (refuse) {
            return -1;
        }
        return knownMapId >= 0 ? knownMapId : nextId++;
    }
}
