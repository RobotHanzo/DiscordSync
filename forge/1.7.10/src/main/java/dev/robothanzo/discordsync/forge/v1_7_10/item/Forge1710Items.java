package dev.robothanzo.discordsync.forge.v1_7_10.item;

import dev.robothanzo.discordsync.forge.v1_7_10.item.icon.ItemIcons;
import dev.robothanzo.discordsync.forge.v1_7_10.item.tooltip.ItemTooltips;
import dev.robothanzo.discordsync.forge.v1_7_10.item.tooltip.ModTooltips;
import dev.robothanzo.discordsync.forge.v1_7_10.platform.ForgePlayer;
import dev.robothanzo.discordsync.core.item.ItemSnapshot;
import dev.robothanzo.discordsync.core.platform.ItemSupport;
import dev.robothanzo.discordsync.core.platform.PlatformLogger;
import dev.robothanzo.discordsync.core.platform.PlatformPlayer;
import dev.robothanzo.discordsync.core.text.McColor;
import dev.robothanzo.discordsync.core.text.TextUtil;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemPotion;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import java.util.List;
import java.util.Optional;

/**
 * Item sharing for 1.7.10: reads the held stack on the server thread and describes it for the core. Everything that
 * the game only offers on the client (tooltip, icon textures) is rebuilt in {@link ItemTooltips} and
 * {@link ItemIcons}; the pictures themselves are drawn by the core's classic renderer, which matches 1.7.10's look.
 */
public final class Forge1710Items implements ItemSupport {

    private final PlatformLogger logger;

    public Forge1710Items(PlatformLogger logger) {
        this.logger = logger;
        ItemIcons.useLogger(logger);
    }

    @Override
    public Optional<ItemSnapshot> heldItem(PlatformPlayer player) {
        if (!(player instanceof ForgePlayer)) {
            return Optional.empty();
        }
        return heldItem(((ForgePlayer) player).handle(), true, true);
    }

    /**
     * Server thread only.
     *
     * @param modLines whether to include the lines mods add to their items (see {@link ModTooltips})
     * @param modIcons whether to run the mods' own icon code to find their textures (see {@link IconReplay})
     */
    public Optional<ItemSnapshot> heldItem(EntityPlayerMP player, boolean modLines, boolean modIcons) {
        return share(player, player.getHeldItem(), modLines, modIcons);
    }

    /**
     * Describes any stack a player shares (the one in their hand, or one they link from a recipe viewer). Server
     * thread only; empty for no item at all.
     */
    public Optional<ItemSnapshot> share(EntityPlayerMP player, ItemStack stack, boolean modLines, boolean modIcons) {
        if (stack == null || stack.getItem() == null || stack.stackSize <= 0) {
            return Optional.empty();
        }
        try {
            return Optional.of(snapshot(player, stack, modLines, modIcons));
        } catch (RuntimeException e) {
            logger.warn("Could not read " + stack.getItem().getClass().getName() + " for chat: " + e);
            return Optional.empty();
        }
    }

    ItemSnapshot snapshot(EntityPlayerMP player, ItemStack stack, boolean modLines, boolean modIcons) {
        Item item = stack.getItem();
        Object registry = Item.itemRegistry.getNameForObject(item);
        String id = registry == null ? item.getClass().getName() : registry.toString();

        McColor rarity = McColor.WHITE;
        try {
            rarity = McColor.valueOf(stack.getRarity().rarityColor.name());
        } catch (IllegalArgumentException | NullPointerException ignored) {
            // a mod's rarity that is not one of the 16 colors is shown white
        }

        ItemSnapshot.Builder builder = ItemSnapshot.builder(id, plainName(stack, id))
            .count(stack.stackSize)
            .rarityColor(rarity)
            .icon(ItemIcons.resolve(stack, modIcons))
            .glint(hasGlint(stack, item))
            .modName(ModNames.displayName(id))
            .hoverPayload(stack.writeToNBT(new NBTTagCompound()).toString());
        if (item.showDurabilityBar(stack)) {
            builder.damage(item.getDurabilityForDisplay(stack));
        }
        for (String line : ItemTooltips.build(player, stack, rarity, modLines, logger)) {
            builder.tooltipLine(line);
        }
        return builder.build();
    }

    private static String plainName(ItemStack stack, String fallback) {
        try {
            String name = TextUtil.stripFormatting(stack.getDisplayName()).trim();
            return name.isEmpty() ? fallback : name;
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /**
     * Whether the item shimmers. {@code Item.hasEffect} is client-only, so this repeats vanilla's rule: enchanted
     * items, plus the few items that always shimmer.
     */
    private static boolean hasGlint(ItemStack stack, Item item) {
        return stack.isItemEnchanted() || item == Items.enchanted_book || item == Items.experience_bottle
            || item == Items.nether_star || item == Items.written_book
            || (item == Items.golden_apple && stack.getItemDamage() > 0) || hasPotionEffects(stack, item);
    }

    /** A potion with effects shimmers. */
    private static boolean hasPotionEffects(ItemStack stack, Item item) {
        if (!(item instanceof ItemPotion)) {
            return false;
        }
        try {
            List<?> effects = ((ItemPotion) item).getEffects(stack);
            return effects != null && !effects.isEmpty();
        } catch (RuntimeException e) {
            return false;
        }
    }
}
