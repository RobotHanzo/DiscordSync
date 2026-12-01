package io.github.robothanzo.discordsync.core.monitor;

/** Coarse lifecycle of the game server. */
public enum ServerState {
    /** Not started yet, or still loading worlds. */
    STARTING,
    /** Ticking normally. */
    RUNNING,
    /** A graceful shutdown is in progress. */
    STOPPING,
    /** The server has stopped (cleanly or not). */
    STOPPED
}
