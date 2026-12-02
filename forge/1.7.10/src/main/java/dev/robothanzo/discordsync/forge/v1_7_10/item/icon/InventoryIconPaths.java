package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;

/** The resource-pack location of an inventory icon exported by a Minecraft client. */
final class InventoryIconPaths {
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private InventoryIconPaths() {
    }

    static IconSpec.Layer fallback(String registry, ItemStack stack) {
        String id = Base64.getUrlEncoder().withoutPadding().encodeToString(registry.getBytes(StandardCharsets.UTF_8));
        String texture = "discordsync:inventory/" + id + "/" + stack.getItemDamage();
        if (stack.hasTagCompound()) {
            NBTTagCompound tag = stack.getTagCompound();
            return IconSpec.Layer.of(texture + "-" + tagKey(tag), texture + "-" + snbtKey(tag), texture);
        }
        return IconSpec.Layer.of(texture);
    }

    /** The same NBT values address the same sprite regardless of compound insertion order. */
    static String tagKey(NBTTagCompound tag) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            writeTag(tag, out);
        } catch (IOException e) {
            return snbtKey(tag);
        }
        return sha256(bytes.toByteArray());
    }

    private static void writeTag(NBTBase tag, DataOutputStream out) throws IOException {
        out.writeByte(tag.getId());
        if (tag instanceof NBTTagCompound) {
            NBTTagCompound compound = (NBTTagCompound) tag;
            List<String> keys = new ArrayList<String>();
            for (Object key : compound.func_150296_c()) {
                keys.add((String) key);
            }
            Collections.sort(keys);
            out.writeInt(keys.size());
            for (String key : keys) {
                out.writeUTF(key);
                writeTag(compound.getTag(key), out);
            }
        } else if (tag instanceof NBTTagList) {
            NBTTagList list = (NBTTagList) tag.copy();
            out.writeInt(list.tagCount());
            for (int i = list.tagCount() - 1; i >= 0; i--) {
                writeTag(list.removeTag(i), out);
            }
        } else {
            NBTTagCompound leaf = new NBTTagCompound();
            leaf.setTag("", tag);
            CompressedStreamTools.write(leaf, out);
        }
    }

    private static String snbtKey(NBTTagCompound tag) {
        return sha256(tag.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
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
