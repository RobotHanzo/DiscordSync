package dev.robothanzo.discordsync.forge.v1_7_10.integration;

import cpw.mods.fml.common.Loader;
import dev.robothanzo.discordsync.core.DiscordSyncCore;
import dev.robothanzo.discordsync.core.config.DiscordSyncConfig;
import dev.robothanzo.discordsync.core.config.Options;
import dev.robothanzo.discordsync.core.item.ItemSnapshot;
import dev.robothanzo.discordsync.forge.v1_7_10.platform.Forge1710Platform;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Optional;

/**
 * NEI's "send link to chat" (Ctrl+L on a bookmark or an item): shared like {@code [item]}.
 *
 * <p>NEI does not send that as chat. The client sends NEI's own packet and the server builds a
 * {@code <Steve> Click to add bookmark: [Diamond Sword]} line itself and broadcasts it, so no chat event ever fires and
 * the line never reached Discord. This stands between the network and NEI's server handler: it looks at the packet,
 * hands it on to NEI untouched (the line in game is NEI's own), and shares the linked item with Discord the way
 * {@code [item]} does, with its picture and tooltip. Links to a recipe or a bookmark group carry no single item and are
 * left alone.
 *
 * <p>NEI and its network library are reached by reflection only, so DiscordSync needs neither, and any change on their
 * side leaves the link unshared rather than breaking chat.
 */
public final class NeiChatLinks {

    private static final String NEI_ID = "NotEnoughItems";
    private static final String CHANNEL = "NEI";
    /** NEI's packet type for a client that sent a link to chat ({@code NEICPH.sendChatLink}). */
    static final int CHAT_LINK_PACKET = 26;
    private static final String PACKET_CLASS = "codechicken.lib.packet.PacketCustom";
    private static final String HANDLER_CLASS = PACKET_CLASS + "$IServerPacketHandler";
    private static final String NEI_HANDLER_CLASS = "codechicken.nei.NEISPH";
    private static final String STACK_INFO_CLASS = "codechicken.nei.recipe.StackInfo";

    /** What happens to a linked item once it is known; only the part that needs the game is left out of the tests. */
    interface Listener {
        void itemLinked(EntityPlayerMP player, NBTTagCompound item);
    }

    private static boolean installed;

    private NeiChatLinks() {
    }

    /** Hooks NEI's server handler when NEI is installed. Call once the server has started, after every mod loaded. */
    public static synchronized void install(final DiscordSyncCore core, final Forge1710Platform platform) {
        if (installed || !Loader.isModLoaded(NEI_ID)) {
            return;
        }
        try {
            installed = hook(NeiChatLinks.class.getClassLoader(), new Listener() {
                @Override
                public void itemLinked(final EntityPlayerMP player, final NBTTagCompound item) {
                    platform.runOnServerThread(new Runnable() {
                        @Override
                        public void run() {
                            share(core, platform, player, item);
                        }
                    });
                }
            });
            if (installed) {
                platform.logger().info("Links NEI sends to chat are shared like [item].");
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            platform.logger().warn("NEI's links to chat will not be shared with Discord: " + e);
        }
    }

    /** Puts {@link Interceptor} in front of NEI's handler. Returns false when the handler is not the expected one. */
    static boolean hook(ClassLoader loader, Listener listener) throws ReflectiveOperationException {
        Class<?> packet = Class.forName(PACKET_CLASS, true, loader);
        Class<?> serverHandler = Class.forName(HANDLER_CLASS, true, loader);
        Class<?> customHandler = Class.forName(PACKET_CLASS + "$ICustomPacketHandler", true, loader);
        // NEI registers a fresh, stateless instance of its handler for the "NEI" channel: use another one behind ours.
        Object original = Class.forName(NEI_HANDLER_CLASS, true, loader).getConstructor().newInstance();
        if (!serverHandler.isInstance(original)) {
            return false;
        }
        Interceptor interceptor = new Interceptor(original, packet.getMethod("getType"), packet.getMethod("getByteBuf"),
            packet.getMethod("readNBTTagCompound"), listener);
        Object proxy = Proxy.newProxyInstance(serverHandler.getClassLoader(), new Class<?>[] {serverHandler}, interceptor);
        packet.getMethod("assignHandler", Object.class, customHandler).invoke(null, CHANNEL, proxy);
        return true;
    }

    /** The linked stack: NEI's own reader first (it also restores fluids), the plain item reader otherwise. */
    static ItemStack stackOf(NBTTagCompound tag, ClassLoader loader) {
        try {
            Object stack = Class.forName(STACK_INFO_CLASS, true, loader).getMethod("loadFromNBT", NBTTagCompound.class)
                .invoke(null, tag);
            if (stack instanceof ItemStack) {
                return (ItemStack) stack;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            // fall through to the vanilla reader
        }
        return ItemStack.loadItemStackFromNBT(tag);
    }

    private static void share(DiscordSyncCore core, Forge1710Platform platform, EntityPlayerMP player,
                              NBTTagCompound tag) {
        try {
            DiscordSyncConfig config = core.config();
            String token = config.get(Options.ITEMS_ENABLED) ? config.get(Options.ITEMS_TOKEN) : "";
            if (token.isEmpty()) {
                return;
            }
            ItemStack stack = stackOf(tag, NeiChatLinks.class.getClassLoader());
            Optional<ItemSnapshot> item = platform.items().share(player, stack, config.get(Options.ITEMS_MOD_TOOLTIPS),
                config.get(Options.ITEMS_MOD_ICONS));
            if (item.isPresent()) {
                core.onPlayerChat(platform.wrap(player), token, item.get());
            }
        } catch (RuntimeException | LinkageError e) {
            // Sharing is a bonus; NEI has already shown the link in game.
            platform.logger().error("Could not share an item NEI linked to chat", e);
        }
    }

    /** Looks at NEI's chat-link packet, then lets NEI handle every packet exactly as it did before. */
    static final class Interceptor implements InvocationHandler {
        private final Object original;
        private final Method getType;
        private final Method getByteBuf;
        private final Method readTag;
        private final Listener listener;

        Interceptor(Object original, Method getType, Method getByteBuf, Method readTag, Listener listener) {
            this.original = original;
            this.getType = getType;
            this.getByteBuf = getByteBuf;
            this.readTag = readTag;
            this.listener = listener;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if (method.getDeclaringClass() == Object.class) {
                switch (method.getName()) {
                    case "equals":
                        return proxy == args[0];
                    case "hashCode":
                        return System.identityHashCode(proxy);
                    default:
                        return "DiscordSync's hook in front of " + original;
                }
            }
            NBTTagCompound linked = null;
            if ("handlePacket".equals(method.getName()) && args != null && args.length == 3) {
                linked = peek(args[0]);
            }
            Object result;
            try {
                result = method.invoke(original, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
            if (linked != null && args[1] instanceof EntityPlayerMP) {
                try {
                    listener.itemLinked((EntityPlayerMP) args[1], linked);
                } catch (RuntimeException e) {
                    // never let sharing get in the way of NEI
                }
            }
            return result;
        }

        /** The item NBT of a chat-link packet, read without consuming it; null for any other packet or link. */
        private NBTTagCompound peek(Object packet) {
            try {
                Object type = getType.invoke(packet);
                if (!(type instanceof Integer) || ((Integer) type).intValue() != CHAT_LINK_PACKET) {
                    return null;
                }
                ByteBuf buffer = (ByteBuf) getByteBuf.invoke(packet);
                int start = buffer.readerIndex();
                NBTTagCompound payload;
                try {
                    payload = (NBTTagCompound) readTag.invoke(packet);
                } finally {
                    buffer.readerIndex(start); // NEI reads the same bytes next
                }
                return payload != null && payload.hasKey("item", 10) ? payload.getCompoundTag("item") : null;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                return null;
            }
        }
    }
}
