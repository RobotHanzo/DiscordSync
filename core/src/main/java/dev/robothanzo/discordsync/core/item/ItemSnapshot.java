package dev.robothanzo.discordsync.core.item;

import dev.robothanzo.discordsync.core.text.McColor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Everything the core needs to know about an item stack, copied out of the game on the server thread so it can be
 * rendered on another thread afterwards. Immutable.
 */
public final class ItemSnapshot {

    private final String id;
    private final String name;
    private final int count;
    private final McColor rarityColor;
    private final List<String> tooltip;
    private final IconSpec icon;
    private final boolean glint;
    private final double damage;
    private final String hoverPayload;
    private final String modName;

    private ItemSnapshot(Builder b) {
        this.id = b.id;
        this.name = b.name;
        this.count = b.count;
        this.rarityColor = b.rarityColor;
        this.tooltip = Collections.unmodifiableList(new ArrayList<String>(b.tooltip));
        this.icon = b.icon;
        this.glint = b.glint;
        this.damage = b.damage;
        this.hoverPayload = b.hoverPayload;
        this.modName = b.modName;
    }

    public static Builder builder(String id, String name) {
        return new Builder(id, name);
    }

    /** The registry name, e.g. {@code minecraft:diamond_sword}. */
    public String id() {
        return id;
    }

    /** The display name without any formatting codes. */
    public String name() {
        return name;
    }

    public int count() {
        return count;
    }

    /** The color the item's name is shown in (white, yellow for rare, aqua for epic...). */
    public McColor rarityColor() {
        return rarityColor;
    }

    /**
     * The lines of the in-game tooltip, formatted with {@code §} codes exactly as the game draws them: the first line
     * (the name) already carries the rarity color and every other line its own color (gray unless stated otherwise).
     */
    public List<String> tooltip() {
        return tooltip;
    }

    public IconSpec icon() {
        return icon;
    }

    /** Whether the item shimmers purple (enchanted). */
    public boolean glint() {
        return glint;
    }

    /** How much of the durability is used up, from 0 (new, or cannot break) to 1 (about to break). */
    public double damage() {
        return damage;
    }

    /**
     * The platform's own serialisation of the stack, used to build the in-game hover tooltip. Only the platform that
     * created the snapshot knows what is in it; the core never looks inside.
     */
    public String hoverPayload() {
        return hoverPayload;
    }

    /**
     * The display name of the mod (or other content pack) that added this item, e.g. {@code Thermal Expansion}; empty
     * for vanilla items. Plugin servers (Spigot, Paper) cannot add items, so their platforms always leave it empty.
     */
    public String modName() {
        return modName;
    }

    /** A string that is equal for two snapshots that render identically; used to cache rendered images. */
    public String cacheKey() {
        StringBuilder sb = new StringBuilder();
        sb.append(id).append('|').append(count).append('|').append(glint).append('|').append(damage).append('|')
            .append(icon).append('|').append(icon.fallback()).append(icon.fallbackFirst() ? "!" : "").append('|')
            .append(modName);
        for (String line : tooltip) {
            sb.append('\n').append(line);
        }
        return sb.toString();
    }

    /** Collects the parts of a snapshot. */
    public static final class Builder {
        private final String id;
        private final String name;
        private int count = 1;
        private McColor rarityColor = McColor.WHITE;
        private final List<String> tooltip = new ArrayList<String>();
        private IconSpec icon = IconSpec.none();
        private boolean glint;
        private double damage;
        private String hoverPayload = "";
        private String modName = "";

        private Builder(String id, String name) {
            this.id = id;
            this.name = name;
        }

        public Builder count(int count) {
            this.count = count;
            return this;
        }

        public Builder rarityColor(McColor color) {
            this.rarityColor = color;
            return this;
        }

        public Builder tooltipLine(String line) {
            this.tooltip.add(line);
            return this;
        }

        public Builder icon(IconSpec icon) {
            this.icon = icon;
            return this;
        }

        public Builder glint(boolean glint) {
            this.glint = glint;
            return this;
        }

        public Builder damage(double damage) {
            this.damage = Math.max(0.0, Math.min(1.0, damage));
            return this;
        }

        public Builder hoverPayload(String payload) {
            this.hoverPayload = payload;
            return this;
        }

        /** The mod that added the item; leave unset (or empty) for vanilla items. */
        public Builder modName(String modName) {
            this.modName = modName == null ? "" : modName;
            return this;
        }

        public ItemSnapshot build() {
            return new ItemSnapshot(this);
        }
    }
}
