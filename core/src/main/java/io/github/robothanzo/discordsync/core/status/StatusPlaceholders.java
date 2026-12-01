package io.github.robothanzo.discordsync.core.status;

import io.github.robothanzo.discordsync.core.platform.ServerStatus;
import io.github.robothanzo.discordsync.core.text.TextUtil;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The values available to the bot status, channel topic and {@code /status} templates. */
public final class StatusPlaceholders {

    private static final int MAX_LISTED_PLAYERS = 10;

    private StatusPlaceholders() {
    }

    /**
     * @return {@code online}, {@code max}, {@code players}, {@code tps}, {@code mspt}, {@code uptime},
     *     {@code version} and {@code motd}
     */
    public static Map<String, String> of(ServerStatus status, long uptimeSeconds, String version) {
        Map<String, String> values = new HashMap<String, String>();
        values.put("online", String.valueOf(status.onlinePlayers()));
        values.put("max", String.valueOf(status.maxPlayers()));
        values.put("players", describePlayers(status.playerNames()));
        values.put("tps", TextUtil.oneDecimal(status.tps()));
        values.put("mspt", TextUtil.oneDecimal(status.mspt()));
        values.put("uptime", TextUtil.formatDuration(uptimeSeconds));
        values.put("version", version);
        values.put("motd", TextUtil.stripFormatting(status.motd()));
        return values;
    }

    static String describePlayers(List<String> names) {
        if (names.isEmpty()) {
            return "nobody";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < names.size() && i < MAX_LISTED_PLAYERS; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(names.get(i));
        }
        if (names.size() > MAX_LISTED_PLAYERS) {
            sb.append(" +").append(names.size() - MAX_LISTED_PLAYERS).append(" more");
        }
        return sb.toString();
    }
}
