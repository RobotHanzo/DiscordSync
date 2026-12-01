package dev.robothanzo.discordsync.forge.v1_7_10.platform;

import net.minecraft.command.ICommandSender;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.util.IChatComponent;
import net.minecraft.world.World;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PermissionLevelsTest {

    /** A sender that, like vanilla, answers "is my level at least N?". */
    private static final class Sender implements ICommandSender {
        private final int level;

        Sender(int level) {
            this.level = level;
        }

        @Override
        public String getCommandSenderName() {
            return "test";
        }

        @Override
        public IChatComponent func_145748_c_() {
            return new ChatComponentText("test");
        }

        @Override
        public void addChatMessage(IChatComponent message) {
        }

        @Override
        public boolean canCommandSenderUseCommand(int permissionLevel, String command) {
            return level >= permissionLevel;
        }

        @Override
        public ChunkCoordinates getPlayerCoordinates() {
            return new ChunkCoordinates(0, 0, 0);
        }

        @Override
        public World getEntityWorld() {
            return null;
        }
    }

    @Test
    void recoversTheExactLevelFromTheGreaterOrEqualCheck() {
        for (int level = 0; level <= 4; level++) {
            assertThat(PermissionLevels.of(new Sender(level))).as("level " + level).isEqualTo(level);
        }
    }

    @Test
    void aSenderThatMayDoNothingIsLevelZero() {
        assertThat(PermissionLevels.of(new Sender(-1))).isZero();
    }
}
