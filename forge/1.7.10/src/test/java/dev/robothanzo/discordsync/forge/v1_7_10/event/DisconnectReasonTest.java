package dev.robothanzo.discordsync.forge.v1_7_10.event;

import dev.robothanzo.discordsync.core.platform.DisconnectInfo;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The adapter classifies disconnects from the components 1.7.10 stores when it closes a connection
 * ({@code NetworkManager.closeChannel}). These are exactly the keys vanilla uses.
 */
class DisconnectReasonTest {

    private static DisconnectInfo.Kind classify(ChatComponentTranslation component) {
        return DisconnectInfo.classify(component.getKey(), "").kind();
    }

    @Test
    void aReadTimeoutIsClassifiedAsATimeout() {
        assertThat(classify(new ChatComponentTranslation("disconnect.timeout"))).isEqualTo(DisconnectInfo.Kind.TIMEOUT);
    }

    @Test
    void aClientThatClosedItsGameIsAQuit() {
        assertThat(classify(new ChatComponentTranslation("disconnect.endOfStream"))).isEqualTo(DisconnectInfo.Kind.QUIT);
        assertThat(classify(new ChatComponentTranslation("disconnect.quitting"))).isEqualTo(DisconnectInfo.Kind.QUIT);
    }

    @Test
    void aNetworkExceptionIsALostConnection() {
        assertThat(classify(new ChatComponentTranslation("disconnect.genericReason", "Internal Exception: x")))
            .isEqualTo(DisconnectInfo.Kind.LOST);
    }

    @Test
    void aKickReasonArrivesAsPlainTextAndIsAKick() {
        // NetHandlerPlayServer.kickPlayerFromServer(reason) closes the channel with a ChatComponentText
        ChatComponentText reason = new ChatComponentText("You have been kicked for flying");

        DisconnectInfo info = DisconnectInfo.classify(null, reason.getUnformattedText());

        assertThat(info.kind()).isEqualTo(DisconnectInfo.Kind.KICKED);
        assertThat(info.reason()).isEqualTo("You have been kicked for flying");
    }
}
