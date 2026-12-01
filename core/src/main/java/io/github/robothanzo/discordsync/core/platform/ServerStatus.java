package io.github.robothanzo.discordsync.core.platform;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Immutable snapshot of the server, produced by the platform and consumed by status displays and Discord commands. */
public final class ServerStatus {

    private final int onlinePlayers;
    private final int maxPlayers;
    private final List<String> playerNames;
    private final double tps;
    private final double mspt;
    private final String motd;

    /**
     * @param tps  ticks per second, or {@link Double#NaN} when the platform cannot tell
     * @param mspt average milliseconds per tick, or {@link Double#NaN}
     */
    public ServerStatus(int onlinePlayers, int maxPlayers, List<String> playerNames, double tps, double mspt,
                        String motd) {
        this.onlinePlayers = onlinePlayers;
        this.maxPlayers = maxPlayers;
        this.playerNames = Collections.unmodifiableList(new ArrayList<String>(playerNames));
        this.tps = tps;
        this.mspt = mspt;
        this.motd = motd == null ? "" : motd;
    }

    public static ServerStatus empty() {
        return new ServerStatus(0, 0, Collections.<String>emptyList(), Double.NaN, Double.NaN, "");
    }

    public int onlinePlayers() {
        return onlinePlayers;
    }

    public int maxPlayers() {
        return maxPlayers;
    }

    public List<String> playerNames() {
        return playerNames;
    }

    public double tps() {
        return tps;
    }

    public double mspt() {
        return mspt;
    }

    public String motd() {
        return motd;
    }
}
