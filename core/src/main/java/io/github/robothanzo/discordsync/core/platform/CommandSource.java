package io.github.robothanzo.discordsync.core.platform;

import io.github.robothanzo.discordsync.core.text.McText;

import java.util.Optional;

/** Whoever ran an in-game {@code /discord} command: the console or a player. */
public interface CommandSource {

    String name();

    boolean isConsole();

    /** The player behind this source; empty for the console. */
    Optional<PlatformPlayer> player();

    /** Operator level; the console is always 4. */
    int permissionLevel();

    /** Sends a message back to whoever ran the command. May be called from any thread (for example after a reload). */
    void sendMessage(McText message);
}
