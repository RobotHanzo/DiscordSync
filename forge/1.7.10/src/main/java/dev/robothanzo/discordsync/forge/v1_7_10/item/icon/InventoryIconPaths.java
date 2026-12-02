package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import net.minecraft.item.ItemStack;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;

/** The resource-pack location of an inventory icon exported by a Minecraft client. */
final class InventoryIconPaths {
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private InventoryIconPaths() {
    }

    static IconSpec.Layer fallback(String registry, ItemStack stack) {
        String id = Base64.getUrlEncoder().withoutPadding().encodeToString(registry.getBytes(StandardCharsets.UTF_8));
        String texture = "discordsync:inventory/" + id + "/" + stack.getItemDamage();
        if (stack.hasTagCompound()) {
            return IconSpec.Layer.of(texture + "-" + sha256(stack.getTagCompound().toString()), texture);
        }
        return IconSpec.Layer.of(texture);
    }

    private static String sha256(String tag) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(tag.getBytes(StandardCharsets.UTF_8));
            char[] text = new char[digest.length * 2];
            for (int i = 0; i < digest.length; i++) {
                int value = digest[i] & 0xFF;
                text[2 * i] = HEX[value >>> 4];
                text[2 * i + 1] = HEX[value & 15];
            }
            return new String(text);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
