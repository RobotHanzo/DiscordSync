package dev.robothanzo.discordsync.forge.v1_7_10.integration;

import codechicken.lib.packet.PacketCustom;
import codechicken.nei.NEISPH;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NeiChatLinksTest {

    private final List<NBTTagCompound> linked = new ArrayList<NBTTagCompound>();
    private final List<EntityPlayerMP> linkers = new ArrayList<EntityPlayerMP>();
    private final EntityPlayerMP steve = Mockito.mock(EntityPlayerMP.class);
    private PacketCustom.IServerPacketHandler front;

    @BeforeEach
    void hookNei() throws Exception {
        PacketCustom.HANDLERS.clear();
        NEISPH.HANDLED.clear();
        NEISPH.failure = null;

        boolean hooked = NeiChatLinks.hook(getClass().getClassLoader(), new NeiChatLinks.Listener() {
            @Override
            public void itemLinked(EntityPlayerMP player, NBTTagCompound item) {
                linkers.add(player);
                linked.add(item);
            }
        });

        assertThat(hooked).isTrue();
        front = (PacketCustom.IServerPacketHandler) PacketCustom.HANDLERS.get("NEI");
    }

    private static NBTTagCompound itemLink() {
        NBTTagCompound item = new NBTTagCompound();
        item.setString("id", "minecraft:diamond_sword");
        item.setInteger("Count", 1);
        NBTTagCompound payload = new NBTTagCompound();
        payload.setString("linkType", "item");
        payload.setTag("item", item);
        return payload;
    }

    @Test
    void neisHandlerIsReplacedByOneThatStandsInFrontOfIt() {
        assertThat(front).isNotNull();
        assertThat(front).isNotInstanceOf(NEISPH.class);
    }

    @Test
    void anItemLinkIsSharedAndStillReachesNeiWithItsWholePayload() {
        front.handlePacket(new PacketCustom(NeiChatLinks.CHAT_LINK_PACKET, itemLink()), steve, null);

        assertThat(linked).hasSize(1);
        assertThat(linked.get(0).getString("id")).isEqualTo("minecraft:diamond_sword");
        assertThat(linkers).containsExactly(steve);
        assertThat(NEISPH.HANDLED).as("NEI reads the same bytes after we looked").hasSize(1);
        assertThat(NEISPH.HANDLED.get(0)).isEqualTo(itemLink());
    }

    @Test
    void aLinkToARecipeOrGroupHasNoItemToShare() {
        NBTTagCompound recipe = new NBTTagCompound();
        recipe.setString("linkType", "recipe");

        front.handlePacket(new PacketCustom(NeiChatLinks.CHAT_LINK_PACKET, recipe), steve, null);

        assertThat(linked).isEmpty();
        assertThat(NEISPH.HANDLED).hasSize(1);
    }

    @Test
    void everyOtherPacketGoesStraightToNei() {
        front.handlePacket(new PacketCustom(1, itemLink()), steve, null);

        assertThat(linked).isEmpty();
        assertThat(NEISPH.HANDLED).hasSize(1);
    }

    @Test
    void whenNeiFailsItsErrorSurfacesUnchangedAndNothingIsShared() {
        NEISPH.failure = new IllegalStateException("boom");

        assertThatThrownBy(() -> front.handlePacket(new PacketCustom(NeiChatLinks.CHAT_LINK_PACKET, itemLink()), steve, null))
            .isSameAs(NEISPH.failure);
        assertThat(linked).isEmpty();
    }

    @Test
    void theProxyBehavesAsAnObject() {
        assertThat(front.toString()).isNotEmpty();
        assertThat(front.equals(front)).isTrue();
        assertThat(front.hashCode()).isEqualTo(front.hashCode());
    }
}
