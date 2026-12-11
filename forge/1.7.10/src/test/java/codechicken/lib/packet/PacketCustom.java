package codechicken.lib.packet;

import cpw.mods.fml.common.network.ByteBufUtils;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.play.INetHandlerPlayServer;

import java.util.HashMap;
import java.util.Map;

/** Stands in for CodeChickenLib's packet class: just the parts DiscordSync reaches by reflection. */
public final class PacketCustom {

    public interface ICustomPacketHandler {
    }

    public interface IServerPacketHandler extends ICustomPacketHandler {
        void handlePacket(PacketCustom packet, EntityPlayerMP sender, INetHandlerPlayServer handler);
    }

    /** The handler assigned to each channel, as CodeChickenLib keeps them. */
    public static final Map<Object, ICustomPacketHandler> HANDLERS = new HashMap<Object, ICustomPacketHandler>();

    private final int type;
    private final ByteBuf buffer = Unpooled.buffer();

    public PacketCustom(int type, NBTTagCompound payload) {
        this.type = type;
        ByteBufUtils.writeTag(buffer, payload);
    }

    public static void assignHandler(Object channel, ICustomPacketHandler handler) {
        HANDLERS.put(channel, handler);
    }

    public int getType() {
        return type;
    }

    public ByteBuf getByteBuf() {
        return buffer;
    }

    public NBTTagCompound readNBTTagCompound() {
        return ByteBufUtils.readTag(buffer);
    }
}
