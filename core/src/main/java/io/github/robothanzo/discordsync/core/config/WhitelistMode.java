package io.github.robothanzo.discordsync.core.config;

/** Who may join the server based on Discord account linking. */
public enum WhitelistMode {
    /** Linking is optional; nobody is turned away. */
    OFF,
    /** Only players who have linked a Discord account may play. */
    LINKED,
    /** Players must be linked and their Discord account must hold one of the required roles. */
    ROLE
}
