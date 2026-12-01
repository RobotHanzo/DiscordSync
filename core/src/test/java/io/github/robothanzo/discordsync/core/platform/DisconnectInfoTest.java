package io.github.robothanzo.discordsync.core.platform;

import org.junit.jupiter.api.Test;

import static io.github.robothanzo.discordsync.core.platform.DisconnectInfo.Kind.KICKED;
import static io.github.robothanzo.discordsync.core.platform.DisconnectInfo.Kind.LOST;
import static io.github.robothanzo.discordsync.core.platform.DisconnectInfo.Kind.QUIT;
import static io.github.robothanzo.discordsync.core.platform.DisconnectInfo.Kind.TIMEOUT;
import static org.assertj.core.api.Assertions.assertThat;

class DisconnectInfoTest {

    @Test
    void timeoutIsDetectedFromTheTranslationKey() {
        assertThat(DisconnectInfo.classify("disconnect.timeout", "Timed out").kind()).isEqualTo(TIMEOUT);
    }

    @Test
    void timeoutIsDetectedFromPlainText() {
        assertThat(DisconnectInfo.classify(null, "Internal Exception: io.netty.handler.timeout.ReadTimeoutException").kind())
            .isEqualTo(TIMEOUT);
        assertThat(DisconnectInfo.classify(null, "Timed out").kind()).isEqualTo(TIMEOUT);
    }

    @Test
    void normalClientQuitVariantsAreQuits() {
        assertThat(DisconnectInfo.classify("disconnect.endOfStream", "End of stream").kind()).isEqualTo(QUIT);
        assertThat(DisconnectInfo.classify("disconnect.quitting", "Quitting").kind()).isEqualTo(QUIT);
        assertThat(DisconnectInfo.classify(null, "Disconnected").kind()).isEqualTo(QUIT);
        assertThat(DisconnectInfo.classify(null, "").kind()).isEqualTo(QUIT);
        assertThat(DisconnectInfo.classify(null, null).kind()).isEqualTo(QUIT);
    }

    @Test
    void plainTextReasonIsAKickAndKeepsTheReason() {
        DisconnectInfo info = DisconnectInfo.classify(null, "Kicked by an operator.");

        assertThat(info.kind()).isEqualTo(KICKED);
        assertThat(info.reason()).isEqualTo("Kicked by an operator.");
    }

    @Test
    void multiplayerDisconnectKeysAreKicks() {
        assertThat(DisconnectInfo.classify("multiplayer.disconnect.kicked", "Kicked").kind()).isEqualTo(KICKED);
        assertThat(DisconnectInfo.classify("multiplayer.disconnect.banned", "You are banned").kind()).isEqualTo(KICKED);
    }

    @Test
    void otherDisconnectKeysAreLostConnections() {
        assertThat(DisconnectInfo.classify("disconnect.lost", "Connection Lost").kind()).isEqualTo(LOST);
        assertThat(DisconnectInfo.classify("disconnect.overflow", "Overflow").kind()).isEqualTo(LOST);
        assertThat(DisconnectInfo.classify("disconnect.genericReason", "Internal Exception: boom").kind()).isEqualTo(LOST);
    }
}
