package io.github.robothanzo.discordsync.forge1710;

import net.minecraft.command.ICommandSender;

/** Works out a command sender's operator level (0-4) using only the sender's own permission check. */
final class PermissionLevels {

    private PermissionLevels() {
    }

    /**
     * Vanilla has no "get level" call, but {@code canCommandSenderUseCommand(level, ...)} answers "is the level
     * at least this high", so the highest level that is accepted is the sender's level.
     */
    static int of(ICommandSender sender) {
        for (int level = 4; level >= 1; level--) {
            if (sender.canCommandSenderUseCommand(level, "discordsync")) {
                return level;
            }
        }
        return 0;
    }
}
