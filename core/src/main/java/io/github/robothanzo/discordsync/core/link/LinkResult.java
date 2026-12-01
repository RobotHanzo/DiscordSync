package io.github.robothanzo.discordsync.core.link;

/** The outcome of trying to complete a link. */
public final class LinkResult {

    public enum Status {
        SUCCESS,
        /** The code is unknown, already used, or of the wrong kind. */
        INVALID_CODE,
        /** The code was valid once but has expired. */
        EXPIRED,
        /** That Minecraft account is already linked to a (different) Discord account. */
        MINECRAFT_ALREADY_LINKED,
        /** That Discord account is already linked to a (different) Minecraft account. */
        DISCORD_ALREADY_LINKED,
        /** Too many wrong codes recently; try again shortly. */
        THROTTLED
    }

    private final Status status;
    private final LinkedAccount account;

    private LinkResult(Status status, LinkedAccount account) {
        this.status = status;
        this.account = account;
    }

    static LinkResult success(LinkedAccount account) {
        return new LinkResult(Status.SUCCESS, account);
    }

    static LinkResult failure(Status status) {
        return new LinkResult(status, null);
    }

    public Status status() {
        return status;
    }

    public boolean isSuccess() {
        return status == Status.SUCCESS;
    }

    /** The new link on success, otherwise {@code null}. */
    public LinkedAccount account() {
        return account;
    }
}
