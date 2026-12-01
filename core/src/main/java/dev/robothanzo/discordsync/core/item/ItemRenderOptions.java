package dev.robothanzo.discordsync.core.item;

/** What to draw and how large; filled from the {@code items.*} settings. Immutable. */
public final class ItemRenderOptions {

    private final boolean icon;
    private final boolean tooltip;
    private final boolean combine;
    private final boolean showMod;
    private final int iconScale;
    private final int tooltipScale;

    public ItemRenderOptions(boolean icon, boolean tooltip, boolean combine, boolean showMod, int iconScale,
                             int tooltipScale) {
        this.icon = icon;
        this.tooltip = tooltip;
        this.combine = combine;
        this.showMod = showMod;
        this.iconScale = Math.max(1, iconScale);
        this.tooltipScale = Math.max(1, tooltipScale);
    }

    /** Draw the item's icon (the "asset"). */
    public boolean icon() {
        return icon;
    }

    /** Draw the item's description as the game shows it on hover. */
    public boolean tooltip() {
        return tooltip;
    }

    /** Put the icon and the description in one picture instead of two. */
    public boolean combine() {
        return combine;
    }

    /** Add the name of the mod that provides a modded item as the last line of the description. */
    public boolean showMod() {
        return showMod;
    }

    /** Output pixels per icon pixel; an icon is 16 pixels wide in the game. */
    public int iconScale() {
        return iconScale;
    }

    /** Output pixels per tooltip pixel. */
    public int tooltipScale() {
        return tooltipScale;
    }

    @Override
    public String toString() {
        return icon + "/" + tooltip + "/" + combine + "/" + showMod + "/" + iconScale + "/" + tooltipScale;
    }
}
