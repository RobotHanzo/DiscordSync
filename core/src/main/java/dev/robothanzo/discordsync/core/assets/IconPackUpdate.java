package dev.robothanzo.discordsync.core.assets;

/** A newer revision of the installed inventory icon pack that an admin can be offered. */
public final class IconPackUpdate {

    private final String name;
    private final int installedRevision;
    private final int latestRevision;
    private final String notes;

    IconPackUpdate(String name, int installedRevision, int latestRevision, String notes) {
        this.name = name;
        this.installedRevision = installedRevision;
        this.latestRevision = latestRevision;
        this.notes = notes;
    }

    /** The pack's display name. */
    public String name() {
        return name;
    }

    public int installedRevision() {
        return installedRevision;
    }

    public int latestRevision() {
        return latestRevision;
    }

    /** What changed in the new revision; empty when the pack list does not say. */
    public String notes() {
        return notes;
    }

    /** One sentence for a log or a chat line, without a command to run. */
    public String summary() {
        return "A newer inventory icon pack is available: " + name + ", revision " + latestRevision
            + " (installed: revision " + installedRevision + ")" + (notes.isEmpty() ? "." : ". " + notes);
    }
}
