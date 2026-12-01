package dev.robothanzo.discordsync.core.testsupport;

import dev.robothanzo.discordsync.core.image.MapPalette;
import dev.robothanzo.discordsync.core.platform.MapSupport;
import dev.robothanzo.discordsync.core.platform.PlatformPlayer;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** A {@link MapSupport} that records every picture it is asked to show. */
public final class RecordingMaps implements MapSupport {

    public final List<byte[]> pixels = new CopyOnWriteArrayList<byte[]>();
    public final List<String> names = new CopyOnWriteArrayList<String>();
    public final List<String> descriptions = new CopyOnWriteArrayList<String>();
    public final List<String> recipients = new CopyOnWriteArrayList<String>();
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
    public boolean show(PlatformPlayer player, byte[] map, String displayName, String description) {
        pixels.add(map);
        names.add(displayName);
        descriptions.add(description);
        recipients.add(player.name());
        return !refuse;
    }
}
