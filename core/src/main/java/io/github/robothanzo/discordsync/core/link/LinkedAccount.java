package io.github.robothanzo.discordsync.core.link;

import java.util.UUID;

/** A Minecraft account bound to a Discord account. */
public final class LinkedAccount {

    private final UUID uuid;
    private final String name;
    private final String discordId;
    private final long linkedAtMillis;

    public LinkedAccount(UUID uuid, String name, String discordId, long linkedAtMillis) {
        this.uuid = uuid;
        this.name = name;
        this.discordId = discordId;
        this.linkedAtMillis = linkedAtMillis;
    }

    public UUID uuid() {
        return uuid;
    }

    /** The player's name when the link was made or last seen. */
    public String name() {
        return name;
    }

    public String discordId() {
        return discordId;
    }

    public long linkedAtMillis() {
        return linkedAtMillis;
    }

    public LinkedAccount withName(String newName) {
        return new LinkedAccount(uuid, newName, discordId, linkedAtMillis);
    }
}
