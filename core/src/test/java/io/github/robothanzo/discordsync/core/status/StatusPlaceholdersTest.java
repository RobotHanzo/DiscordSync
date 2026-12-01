package io.github.robothanzo.discordsync.core.status;

import io.github.robothanzo.discordsync.core.platform.ServerStatus;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class StatusPlaceholdersTest {

    @Test
    void providesEveryDocumentedPlaceholder() {
        ServerStatus status = new ServerStatus(2, 10, java.util.Arrays.asList("Steve", "Alex"), 19.97, 38.4, "§6Hello");

        Map<String, String> values = StatusPlaceholders.of(status, 90061, "1.7.10");

        assertThat(values).containsEntry("online", "2").containsEntry("max", "10")
            .containsEntry("players", "Steve, Alex").containsEntry("tps", "20.0").containsEntry("mspt", "38.4")
            .containsEntry("uptime", "1d 1h 1m").containsEntry("version", "1.7.10")
            .containsEntry("motd", "Hello");
    }

    @Test
    void unknownTpsShowsAQuestionMark() {
        Map<String, String> values = StatusPlaceholders.of(ServerStatus.empty(), 0, "1.7.10");

        assertThat(values).containsEntry("tps", "?").containsEntry("mspt", "?").containsEntry("players", "nobody");
    }

    @Test
    void longPlayerListsAreAbbreviated() {
        List<String> names = new ArrayList<String>();
        for (int i = 1; i <= 14; i++) {
            names.add("P" + i);
        }

        String shown = StatusPlaceholders.describePlayers(names);

        assertThat(shown).startsWith("P1, P2").contains("P10").doesNotContain("P11").endsWith("+4 more");
    }

    @Test
    void emptyListIsNobody() {
        assertThat(StatusPlaceholders.describePlayers(Collections.<String>emptyList())).isEqualTo("nobody");
    }
}
