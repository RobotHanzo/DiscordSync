package io.github.robothanzo.discordsync.core.platform;

import io.github.robothanzo.discordsync.core.text.McText;

import java.util.UUID;

/** An online player as seen by the core. */
public interface PlatformPlayer {

    UUID uuid();

    String name();

    /** Vanilla operator level, 0 (normal player) to 4 (full operator). */
    int permissionLevel();

    void sendMessage(McText message);

    /** Disconnects the player. Must only be called on the server thread. */
    void kick(McText reason);
}
