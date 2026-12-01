package dev.robothanzo.discordsync.forge.v1_7_10.item.tooltip;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.MultiANewArrayInsnNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.TypeInsnNode;
import sun.misc.Unsafe;

import java.io.IOException;
import java.io.InputStream;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Runs a mod item's {@code addInformation} even though the game removed it.
 *
 * <p>Mods mark that method (and others) {@code @SideOnly(Side.CLIENT)}, because the hover tooltip is a client thing,
 * and FML deletes everything so marked from a dedicated server. The lines a mod puts in a tooltip (tool stats,
 * energy, hints) are plain text built from the stack's NBT, so most of the time nothing about them really needs a
 * client; only the method is gone. The class file is still in the mod's jar, though, so this rebuilds the item's
 * classes from it:
 * <ul>
 *   <li>the classes are loaded again, privately, under the same names (the server's own classes are untouched and
 *       the copies are never registered anywhere);</li>
 *   <li>their static initialisers are dropped, so nothing in the mod runs a second time, and their static fields are
 *       filled in from the real classes instead;</li>
 *   <li>every method that mentions a client-only class ({@code net.minecraft.client}, LWJGL...) is dropped, so the
 *       copies can be verified and loaded on a server;</li>
 *   <li>a call to the game's own {@code addInformation} (which is empty, and also removed) is skipped;</li>
 *   <li>to ask for the lines, a blank instance of the copy is made, its fields are filled in from the real item,
 *       and the method is called on that.</li>
 * </ul>
 * Anything that cannot be done (a class file newer than ASM reads, a tooltip that really does need the client)
 * ends in an exception the caller turns into "this item adds no lines"; lines added before the problem are kept.
 */
public final class GhostItems {

    private static final String SIDE_ONLY = "Lcpw/mods/fml/relauncher/SideOnly;";
    private static final String[] NAMES = {"addInformation", "func_77624_a"};
    private static final String DESCRIPTOR =
        "(Lnet/minecraft/item/ItemStack;Lnet/minecraft/entity/player/EntityPlayer;Ljava/util/List;Z)V";
    /** Packages that only a game client (or its libraries) has. */
    private static final String[] CLIENT = {"net/minecraft/client/", "cpw/mods/fml/client/", "net/minecraftforge/client/",
        "org/lwjgl/", "paulscode/"};
    private static final Unsafe UNSAFE = unsafe();

    private GhostItems() {
    }

    private static Unsafe unsafe() {
        try {
            Field field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            return (Unsafe) field.get(null);
        } catch (Exception | LinkageError e) {
            return null;
        }
    }

    /** Whether this class and the classes above it are the mod's own (and so can be rebuilt from its jar). */
    private static boolean isMod(Class<?> type) {
        String name = type.getName();
        return type.getClassLoader() != null && !name.startsWith("net.minecraft.") && !name.startsWith("net.minecraftforge.")
            && !name.startsWith("cpw.mods.") && !name.startsWith("java.") && !name.startsWith("javax.");
    }

    // ------------------------------------------------------------------ the plan for one class of item

    /** What it takes to ask one class of item for its tooltip lines. */
    static final class Plan {
        private final Class<?>[] ghosts;
        private final List<Pair> fields;
        private final MethodHandle method;

        private Plan(Class<?>[] ghosts, List<Pair> fields, MethodHandle method) {
            this.ghosts = ghosts;
            this.fields = fields;
            this.method = method;
        }

        /** The rebuilt copy of the item's own class (for tests). */
        Class<?> ghost() {
            return ghosts[0];
        }

        /** Adds the item's own tooltip lines to {@code lines} (they may be partial when this throws). */
        void addTo(Object item, ItemStack stack, EntityPlayer player, List<Object> lines) throws Throwable {
            Object copy = UNSAFE.allocateInstance(ghosts[0]);
            for (Pair pair : fields) {
                pair.copy(item, copy);
            }
            method.invokeWithArguments(copy, stack, player, lines, Boolean.FALSE);
        }
    }

    /** A field of the real class and the field of the copy that mirrors it. */
    private static final class Pair {
        private final Field from;
        private final Field to;

        Pair(Field from, Field to) {
            this.from = from;
            this.to = to;
            from.setAccessible(true);
            to.setAccessible(true);
        }

        void copy(Object real, Object copy) throws IllegalAccessException {
            try {
                if (Modifier.isStatic(to.getModifiers())) {
                    Object value = from.get(null);
                    if (Modifier.isFinal(to.getModifiers())) {
                        putStatic(to, value);
                    } else {
                        to.set(null, value);
                    }
                } else {
                    to.set(copy, from.get(real));
                }
            } catch (IllegalArgumentException e) {
                // the value is of a class that has a copy of its own here; it is simply left unset
            }
        }
    }

    private static void putStatic(Field field, Object value) {
        Object base = UNSAFE.staticFieldBase(field);
        long offset = UNSAFE.staticFieldOffset(field);
        Class<?> type = field.getType();
        if (type == int.class) {
            UNSAFE.putInt(base, offset, (Integer) value);
        } else if (type == boolean.class) {
            UNSAFE.putBoolean(base, offset, (Boolean) value);
        } else if (type == long.class) {
            UNSAFE.putLong(base, offset, (Long) value);
        } else if (type == double.class) {
            UNSAFE.putDouble(base, offset, (Double) value);
        } else if (type == float.class) {
            UNSAFE.putFloat(base, offset, (Float) value);
        } else if (type == byte.class) {
            UNSAFE.putByte(base, offset, (Byte) value);
        } else if (type == short.class) {
            UNSAFE.putShort(base, offset, (Short) value);
        } else if (type == char.class) {
            UNSAFE.putChar(base, offset, (Character) value);
        } else {
            UNSAFE.putObject(base, offset, value);
        }
    }

    /**
     * The plan for an item class, or {@code null} when nothing was removed from it (the loaded classes still have
     * their {@code addInformation}, so the ordinary way works).
     */
    static Plan plan(Class<?> type) throws Throwable {
        if (UNSAFE == null) {
            throw new IllegalStateException("no way to make a blank instance on this Java");
        }
        List<Class<?>> real = new ArrayList<Class<?>>();
        for (Class<?> c = type; c != null && isMod(c); c = c.getSuperclass()) {
            real.add(c);
        }
        Map<String, ClassNode> nodes = new LinkedHashMap<String, ClassNode>();
        String methodName = null;
        boolean removed = false;
        for (Class<?> c : real) {
            ClassNode node = read(c);
            nodes.put(c.getName(), node);
            for (MethodNode m : node.methods) {
                if (isTooltipMethod(m)) {
                    methodName = methodName == null ? m.name : methodName;
                    removed |= clientOnly(m);
                }
            }
        }
        if (!removed || methodName == null) {
            return null;
        }

        Map<String, byte[]> classes = new HashMap<String, byte[]>();
        for (ClassNode node : nodes.values()) {
            rebuild(node);
            ClassWriter writer = new ClassWriter(0);
            node.accept(writer);
            classes.put(node.name.replace('/', '.'), writer.toByteArray());
        }
        ClassLoader loader = new CopyLoader(type.getClassLoader(), classes);
        Class<?>[] ghosts = new Class<?>[real.size()];
        for (int i = 0; i < ghosts.length; i++) {
            ghosts[i] = Class.forName(real.get(i).getName(), false, loader);
        }

        List<Pair> fields = new ArrayList<Pair>();
        for (int i = 0; i < ghosts.length; i++) {
            for (Field f : real.get(i).getDeclaredFields()) {
                try {
                    fields.add(new Pair(f, ghosts[i].getDeclaredField(f.getName())));
                } catch (NoSuchFieldException e) {
                    // dropped because its type is client-only
                }
            }
        }
        for (Class<?> c = real.get(real.size() - 1).getSuperclass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) { // the game's own part of the item (name, stack size...)
                if (!Modifier.isStatic(f.getModifiers())) {
                    fields.add(new Pair(f, f));
                }
            }
        }
        MethodHandle method = MethodHandles.lookup().findVirtual(ghosts[0], methodName,
            MethodType.methodType(void.class, ItemStack.class, EntityPlayer.class, List.class, boolean.class));
        return new Plan(ghosts, fields, method);
    }

    // ------------------------------------------------------------------ reading and rebuilding classes

    private static ClassNode read(Class<?> type) throws IOException {
        ClassLoader loader = type.getClassLoader();
        try (InputStream in = loader.getResourceAsStream(type.getName().replace('.', '/') + ".class")) {
            if (in == null) {
                throw new IOException("the class file of " + type.getName() + " cannot be read");
            }
            ClassNode node = new ClassNode();
            new ClassReader(in).accept(node, 0);
            return node;
        }
    }

    private static boolean isTooltipMethod(MethodNode method) {
        if (!DESCRIPTOR.equals(method.desc)) {
            return false;
        }
        for (String name : NAMES) {
            if (name.equals(method.name)) {
                return true;
            }
        }
        return false;
    }

    /** Whether the method is marked as existing only on a client, which means FML removed it from the server. */
    private static boolean clientOnly(MethodNode method) {
        if (method.visibleAnnotations != null) {
            for (AnnotationNode annotation : method.visibleAnnotations) {
                if (SIDE_ONLY.equals(annotation.desc) && annotation.values != null) {
                    for (Object value : annotation.values) { // an enum constant is stored as {descriptor, name}
                        if (value instanceof String[] && ((String[]) value).length == 2
                            && "CLIENT".equals(((String[]) value)[1])) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    /** Makes a class safe to load on a server: no initialiser, nothing that needs a client. */
    private static void rebuild(ClassNode node) {
        for (Iterator<MethodNode> it = node.methods.iterator(); it.hasNext(); ) {
            MethodNode method = it.next();
            if (method.name.equals("<clinit>")) {
                it.remove();
            } else if (isTooltipMethod(method)) {
                skipGameSuperCalls(method);
            } else if (touchesClient(method)) {
                it.remove();
            }
        }
        for (Iterator<FieldNode> it = node.fields.iterator(); it.hasNext(); ) {
            if (mentionsClient(it.next().desc)) {
                it.remove();
            }
        }
    }

    /** {@code super.addInformation(...)} into the game's empty (and removed) method: five values to throw away. */
    private static void skipGameSuperCalls(MethodNode method) {
        List<MethodInsnNode> calls = new ArrayList<MethodInsnNode>();
        for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) insn;
                if (call.getOpcode() == Opcodes.INVOKESPECIAL && call.owner.startsWith("net/minecraft/")
                    && DESCRIPTOR.equals(call.desc) && (NAMES[0].equals(call.name) || NAMES[1].equals(call.name))) {
                    calls.add(call);
                }
            }
        }
        for (MethodInsnNode call : calls) {
            for (int i = 0; i < 5; i++) { // this, stack, player, lines, advanced
                method.instructions.insertBefore(call, new InsnNode(Opcodes.POP));
            }
            method.instructions.remove(call);
        }
    }

    private static boolean touchesClient(MethodNode method) {
        if (mentionsClient(method.desc)) {
            return true;
        }
        if (method.exceptions != null) {
            for (String exception : method.exceptions) {
                if (mentionsClient(exception)) {
                    return true;
                }
            }
        }
        if (method.tryCatchBlocks != null) {
            for (TryCatchBlockNode block : method.tryCatchBlocks) {
                if (block.type != null && mentionsClient(block.type)) {
                    return true;
                }
            }
        }
        for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) insn;
                if (mentionsClient(call.owner) || mentionsClient(call.desc)) {
                    return true;
                }
            } else if (insn instanceof FieldInsnNode) {
                FieldInsnNode field = (FieldInsnNode) insn;
                if (mentionsClient(field.owner) || mentionsClient(field.desc)) {
                    return true;
                }
            } else if (insn instanceof TypeInsnNode) {
                if (mentionsClient(((TypeInsnNode) insn).desc)) {
                    return true;
                }
            } else if (insn instanceof LdcInsnNode) {
                Object constant = ((LdcInsnNode) insn).cst;
                if (constant instanceof Type && mentionsClient(constant.toString())) {
                    return true;
                }
            } else if (insn instanceof MultiANewArrayInsnNode) {
                if (mentionsClient(((MultiANewArrayInsnNode) insn).desc)) {
                    return true;
                }
            } else if (insn instanceof InvokeDynamicInsnNode) {
                InvokeDynamicInsnNode dynamic = (InvokeDynamicInsnNode) insn;
                if (mentionsClient(dynamic.desc)) {
                    return true;
                }
                for (Object argument : dynamic.bsmArgs) {
                    if (argument instanceof Type && mentionsClient(argument.toString())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean mentionsClient(String name) {
        for (String client : CLIENT) {
            if (name.contains(client)) {
                return true;
            }
        }
        return false;
    }

    /** Loads the rebuilt classes under their own names; everything else comes from the mod's loader as usual. */
    private static final class CopyLoader extends ClassLoader {
        private final Map<String, byte[]> classes;

        CopyLoader(ClassLoader parent, Map<String, byte[]> classes) {
            super(parent);
            this.classes = classes;
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded == null) {
                    byte[] bytes = classes.get(name);
                    if (bytes == null) {
                        return super.loadClass(name, resolve);
                    }
                    loaded = defineClass(name, bytes, 0, bytes.length);
                }
                if (resolve) {
                    resolveClass(loaded);
                }
                return loaded;
            }
        }
    }
}
