package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagInt;
import net.minecraft.nbt.NBTTagList;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class InventoryIconPathsTest {
    @Test
    void compoundInsertionOrderDoesNotChangeTheCapturedIconKey() {
        // These two keys share a Java hash code, so their order in the NBT string depends on insertion order.
        NBTTagCompound first = new NBTTagCompound();
        first.setInteger("FB", 1);
        first.setInteger("Ea", 2);
        NBTTagCompound second = new NBTTagCompound();
        second.setInteger("Ea", 2);
        second.setInteger("FB", 1);

        assertThat(first.toString()).isNotEqualTo(second.toString());
        assertThat(InventoryIconPaths.tagKey(first)).isEqualTo(InventoryIconPaths.tagKey(second));
    }

    @Test
    void differentListOrdersAndArrayValuesKeepDifferentKeys() {
        assertThat(InventoryIconPaths.tagKey(which(1, 2, new byte[] {3})))
            .isNotEqualTo(InventoryIconPaths.tagKey(which(2, 1, new byte[] {3})))
            .isNotEqualTo(InventoryIconPaths.tagKey(which(1, 2, new byte[] {4})));
    }

    private static NBTTagCompound which(int first, int second, byte[] bytes) {
        NBTTagList list = new NBTTagList();
        list.appendTag(new NBTTagInt(first));
        list.appendTag(new NBTTagInt(second));
        NBTTagCompound tag = new NBTTagCompound();
        tag.setTag("parts", list);
        tag.setByteArray("colors", bytes);
        return tag;
    }
}
