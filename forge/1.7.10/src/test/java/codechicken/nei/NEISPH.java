package codechicken.nei;

import codechicken.lib.packet.PacketCustom;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.play.INetHandlerPlayServer;

import java.util.ArrayList;
import java.util.List;

/** Stands in for NEI's server packet handler: it reads the payload the way the real one does and records it. */
public class NEISPH implements PacketCustom.IServerPacketHandler {

    public static final List<NBTTagCompound> HANDLED = new ArrayList<NBTTagCompound>();
    public static RuntimeException failure;

    @Override
    public void handlePacket(PacketCustom packet, EntityPlayerMP sender, INetHandlerPlayServer handler) {
        if (failure != null) {
            throw failure;
        }
        HANDLED.add(packet.readNBTTagCompound());
    }
}
