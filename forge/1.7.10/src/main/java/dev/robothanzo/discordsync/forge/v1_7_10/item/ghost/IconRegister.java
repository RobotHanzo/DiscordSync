package dev.robothanzo.discordsync.forge.v1_7_10.item.ghost;

import net.minecraft.util.IIcon;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * Stands in for the client's {@code IIconRegister}, the object a mod is handed to say which textures it uses
 * ({@code register.registerIcon("modid:name")}). A server has no such object (the interface is client-only), so a
 * copy of the mod's classes (see {@link Ghost}) gets an interface of the same name and this recorder behind it: every
 * name the mod registers comes back as an {@link IIcon} that remembers its name, which is all that is needed to know
 * which texture an item or block is drawn with.
 */
public final class IconRegister {

    /** Where the textures go: the item atlas ({@code textures/items}) or the block atlas ({@code textures/blocks}). */
    public enum Atlas {
        ITEMS("items"), BLOCKS("blocks");

        private final String folder;

        Atlas(String folder) {
            this.folder = folder;
        }

        public String folder() {
            return folder;
        }
    }

    /** An icon that knows the name it was registered under. */
    public interface Named {
        /** The registered name, as the mod wrote it ({@code modid:path} or just {@code path}). */
        String iconName();

        Atlas atlas();
    }

    private IconRegister() {
    }

    /** An interface with the client's name and shape ({@code registerIcon} under both its names). */
    static byte[] interfaceBytes() {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE, Ghost.REGISTER_INTERNAL,
            null, "java/lang/Object", null);
        for (String name : new String[] {"func_94245_a", "registerIcon"}) {
            writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, name, "(Ljava/lang/String;)Lnet/minecraft/util/IIcon;",
                null, null).visitEnd();
        }
        writer.visitEnd();
        return writer.toByteArray();
    }

    /** A register to hand to a copy's {@code registerIcons}; everything registered into it is for {@code atlas}. */
    public static Object create(Ghost ghost, final Atlas atlas) throws ClassNotFoundException {
        return Proxy.newProxyInstance(ghost.loader(), new Class<?>[] {ghost.registerType()}, new InvocationHandler() {
            @Override
            public Object invoke(Object proxy, Method method, Object[] args) {
                String name = method.getName();
                if ((name.equals("registerIcon") || name.equals("func_94245_a")) && args != null && args.length == 1) {
                    return icon(atlas, String.valueOf(args[0]));
                }
                return defaultValue(method.getReturnType());
            }
        });
    }

    /** An icon remembering its name. */
    public static IIcon icon(final Atlas atlas, final String name) {
        return (IIcon) Proxy.newProxyInstance(Named.class.getClassLoader(), new Class<?>[] {IIcon.class, Named.class},
            new InvocationHandler() {
                @Override
                public Object invoke(Object proxy, Method method, Object[] args) {
                    String called = method.getName();
                    if (called.equals("iconName") || called.equals("getIconName") || called.equals("func_94215_i")) {
                        return name;
                    }
                    if (called.equals("atlas")) {
                        return atlas;
                    }
                    if (called.equals("toString")) {
                        return atlas.folder() + ":" + name;
                    }
                    if (called.equals("hashCode")) {
                        return System.identityHashCode(proxy);
                    }
                    if (called.equals("equals")) {
                        return proxy == args[0];
                    }
                    return defaultValue(method.getReturnType());
                }
            });
    }

    private static Object defaultValue(Class<?> type) {
        if (type == boolean.class) {
            return Boolean.FALSE;
        } else if (type == int.class) {
            return 0;
        } else if (type == long.class) {
            return 0L;
        } else if (type == float.class) {
            return 0f;
        } else if (type == double.class) {
            return 0d;
        } else if (type == short.class) {
            return (short) 0;
        } else if (type == byte.class) {
            return (byte) 0;
        } else if (type == char.class) {
            return (char) 0;
        }
        return null;
    }
}
