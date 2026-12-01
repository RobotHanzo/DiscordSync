package dev.robothanzo.discordsync.forge.v1_7_10.item.tooltip;

import dev.robothanzo.discordsync.forge.v1_7_10.item.ModNames;
import com.google.common.collect.Multimap;
import dev.robothanzo.discordsync.core.platform.PlatformLogger;
import dev.robothanzo.discordsync.core.text.McColor;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.EnumCreatureAttribute;
import net.minecraft.entity.ai.attributes.AttributeModifier;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemEditableBook;
import net.minecraft.item.ItemPotion;
import net.minecraft.item.ItemRecord;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.StatCollector;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Rebuilds the text of the vanilla 1.7.10 hover tooltip on the server.
 *
 * <p>{@code ItemStack.getTooltip} and {@code Item.addInformation} are client-only in 1.7.10: Forge strips them from a
 * dedicated server, so calling them would crash. This follows the same steps as the vanilla method (name, the item's
 * own lines, enchantments, dye, lore, attribute modifiers, unbreakable) from data that is available on a server, and
 * adds what vanilla's client-only {@code addInformation} would say for the items that matter. Modded items get their
 * lines from their own {@code addInformation} when the mod left it callable on the server.
 *
 * <p>Lines are formatted with {@code §} codes; every line after the first starts gray, exactly as the GUI does.
 */
public final class ItemTooltips {

    /** The attack damage modifier's id; {@code Item.field_111210_e} is protected, so it is copied here. */
    private static final UUID ATTACK_DAMAGE_ID = UUID.fromString("CB3F55D3-645C-4F38-A497-9C13A33DB5CF");
    /** Potion ids vanilla shows in red: slowness, mining fatigue, instant damage, nausea, blindness, hunger, weakness, poison, wither. */
    private static final int[] HARMFUL_POTIONS = {2, 4, 7, 9, 15, 17, 18, 19, 20};
    private static final String GRAY = "§7";

    private ItemTooltips() {
    }

    public static List<String> build(EntityPlayer player, ItemStack stack, McColor rarity, boolean modLines,
                              PlatformLogger logger) {
        Item item = stack.getItem();
        List<String> lines = new ArrayList<String>();

        String name = displayName(stack);
        if (stack.hasDisplayName()) {
            name = "§o" + name + "§r";
        } else if (item == Items.filled_map) {
            name = name + " #" + stack.getItemDamage();
        }
        lines.add("§" + rarity.code() + name);

        List<String> own = new ArrayList<String>();
        vanillaInformation(item, stack, own);
        if (!ModNames.namespace(String.valueOf(Item.itemRegistry.getNameForObject(item))).equals("minecraft")) {
            own.addAll(ModTooltips.lines(item, stack, player, modLines, logger));
        }
        for (String line : own) {
            lines.add(GRAY + line);
        }

        if (stack.hasTagCompound()) {
            NBTTagList enchantments = stack.getEnchantmentTagList();
            if (enchantments != null) {
                for (int i = 0; i < enchantments.tagCount(); i++) {
                    NBTTagCompound entry = enchantments.getCompoundTagAt(i);
                    String enchantment = enchantment(entry.getShort("id"), entry.getShort("lvl"));
                    if (enchantment != null) {
                        lines.add(GRAY + enchantment);
                    }
                }
            }
            NBTTagCompound tag = stack.getTagCompound();
            if (tag.hasKey("display", 10)) {
                NBTTagCompound display = tag.getCompoundTag("display");
                if (display.hasKey("color", 3)) {
                    lines.add(GRAY + "§o" + StatCollector.translateToLocal("item.dyed"));
                }
                if (display.hasKey("Lore", 9)) {
                    NBTTagList lore = display.getTagList("Lore", 8);
                    for (int i = 0; i < lore.tagCount(); i++) {
                        lines.add(GRAY + "§5§o" + lore.getStringTagAt(i));
                    }
                }
            }
        }

        attributeLines(stack, lines);

        if (stack.hasTagCompound() && stack.getTagCompound().getBoolean("Unbreakable")) {
            lines.add(GRAY + "§9" + StatCollector.translateToLocal("item.unbreakable"));
        }
        return lines;
    }

    private static String displayName(ItemStack stack) {
        try {
            String name = stack.getDisplayName();
            return name == null ? "" : name;
        } catch (RuntimeException e) {
            return String.valueOf(Item.itemRegistry.getNameForObject(stack.getItem()));
        }
    }

    private static String enchantment(int id, int level) {
        if (id < 0 || id >= Enchantment.enchantmentsList.length || Enchantment.enchantmentsList[id] == null) {
            return null;
        }
        return Enchantment.enchantmentsList[id].getTranslatedName(level);
    }

    // ------------------------------------------------------------------ attribute modifiers

    private static void attributeLines(ItemStack stack, List<String> lines) {
        Multimap<?, ?> modifiers = stack.getAttributeModifiers();
        if (modifiers.isEmpty()) {
            return;
        }
        DecimalFormat format = new DecimalFormat("#.###", DecimalFormatSymbols.getInstance(Locale.ROOT));
        lines.add(GRAY);
        for (Map.Entry<?, ?> entry : modifiers.entries()) {
            AttributeModifier modifier = (AttributeModifier) entry.getValue();
            double amount = modifier.getAmount();
            if (modifier.getID().equals(ATTACK_DAMAGE_ID)) {
                amount += EnchantmentHelper.func_152377_a(stack, EnumCreatureAttribute.UNDEFINED);
            }
            int operation = modifier.getOperation();
            double shown = operation == 1 || operation == 2 ? amount * 100.0 : amount;
            String attribute = StatCollector.translateToLocal("attribute.name." + entry.getKey());
            if (amount > 0.0) {
                lines.add(GRAY + "§9" + StatCollector.translateToLocalFormatted("attribute.modifier.plus." + operation,
                    format.format(shown), attribute));
            } else if (amount < 0.0) {
                lines.add(GRAY + "§c" + StatCollector.translateToLocalFormatted("attribute.modifier.take." + operation,
                    format.format(-shown), attribute));
            }
        }
    }

    // ------------------------------------------------------------------ what addInformation says in vanilla

    private static void vanillaInformation(Item item, ItemStack stack, List<String> out) {
        if (item instanceof ItemPotion) {
            potion((ItemPotion) item, stack, out);
        } else if (item == Items.enchanted_book) {
            if (stack.hasTagCompound()) {
                NBTTagList stored = stack.getTagCompound().getTagList("StoredEnchantments", 10);
                for (int i = 0; i < stored.tagCount(); i++) {
                    NBTTagCompound entry = stored.getCompoundTagAt(i);
                    String enchantment = enchantment(entry.getShort("id"), entry.getShort("lvl"));
                    if (enchantment != null) {
                        out.add(enchantment);
                    }
                }
            }
        } else if (item instanceof ItemEditableBook) {
            if (stack.hasTagCompound()) {
                String author = stack.getTagCompound().getString("author");
                if (!author.isEmpty()) {
                    out.add(StatCollector.translateToLocalFormatted("book.byAuthor", author));
                }
            }
        } else if (item instanceof ItemRecord) {
            out.add(StatCollector.translateToLocal("item.record." + ((ItemRecord) item).recordName + ".desc"));
        }
    }

    private static void potion(ItemPotion item, ItemStack stack, List<String> out) {
        List<?> effects = item.getEffects(stack);
        if (effects == null || effects.isEmpty()) {
            out.add(StatCollector.translateToLocal("potion.empty").trim());
            return;
        }
        for (Object o : effects) {
            PotionEffect effect = (PotionEffect) o;
            String text = StatCollector.translateToLocal(effect.getEffectName());
            if (effect.getAmplifier() > 0) {
                text += " " + StatCollector.translateToLocal("potion.potency." + effect.getAmplifier());
            }
            if (effect.getDuration() > 20) {
                int seconds = effect.getDuration() / 20;
                text += " (" + seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60 + ")";
            }
            out.add((isHarmful(effect.getPotionID()) ? "§c" : "") + text);
        }
    }

    private static boolean isHarmful(int potionId) {
        for (int id : HARMFUL_POTIONS) {
            if (id == potionId) {
                return true;
            }
        }
        return false;
    }
}
