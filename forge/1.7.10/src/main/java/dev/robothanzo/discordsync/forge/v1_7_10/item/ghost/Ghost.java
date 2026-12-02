package dev.robothanzo.discordsync.forge.v1_7_10.item.ghost;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InnerClassNode;
import org.objectweb.asm.tree.InsnList;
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
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A server-safe copy of a mod item's or block's classes, rebuilt from the mod's jar.
 *
 * <p>Mods mark methods {@code @SideOnly(Side.CLIENT)} (the hover tooltip, the icons an item or block is drawn with) and
 * FML deletes everything so marked from a dedicated server. A server never needs them, but this mod does: to put a
 * picture of an item in Discord it needs the very things a client would show. The class files are still in the mod's
 * jar, so the classes are loaded again, privately, under the same names, with these changes:
 * <ul>
 *   <li>static initialisers are dropped (nothing in the mod runs a second time) and the static fields are filled in
 *       from the real classes instead;</li>
 *   <li>every method that mentions a client-only class ({@code net.minecraft.client}, LWJGL...) is dropped so the copy
 *       can be loaded on a server, with one exception: {@code IIconRegister}, the object a client hands to a mod to
 *       register its textures, which is replaced by an interface of the same name that records what is asked of it
 *       (see {@link IconRegister});</li>
 *   <li>the game's own {@code itemIcon} and {@code blockIcon} fields, which a server does not have either, are kept
 *       in a side table ({@link IconSlots});</li>
 *   <li>a call to the game's own (empty, removed) {@code addInformation} is skipped.</li>
 * </ul>
 * To call something, a blank instance of the copy is made and its fields are filled in from the real object.
 * Anything that cannot be done ends in an exception the caller treats as "this thing offers nothing".
 */
public final class Ghost {

    private static final String SIDE_ONLY = "Lcpw/mods/fml/relauncher/SideOnly;";
    public static final String[] TOOLTIP_NAMES = {"addInformation", "func_77624_a"};
    public static final String TOOLTIP_DESCRIPTOR =
        "(Lnet/minecraft/item/ItemStack;Lnet/minecraft/entity/player/EntityPlayer;Ljava/util/List;Z)V";
    static final String REGISTER_INTERNAL = "net/minecraft/client/renderer/texture/IIconRegister";
    private static final String ICON_DESCRIPTOR = "Lnet/minecraft/util/IIcon;";
    private static final String SLOTS = Type.getInternalName(IconSlots.class);
    /** Packages that only a game client (or its libraries) has. */
    private static final String[] CLIENT = {"net/minecraft/client/", "cpw/mods/fml/client/", "net/minecraftforge/client/",
        "org/lwjgl/", "org/lwjglx/", "paulscode/"};
    private static final Unsafe UNSAFE = unsafe();

    private final Class<?>[] real;
    private final Class<?>[] copies;
    private final ClassLoader loader;
    private final List<Pair> fields;
    private final boolean removedTooltip;
    private final Class<?> registerType;
    private final java.util.Set<String> classNames;

    private Ghost(Class<?>[] real, Class<?>[] copies, ClassLoader loader, List<Pair> fields, boolean removedTooltip,
                  Class<?> registerType, java.util.Set<String> classNames) {
        this.classNames = classNames;
        this.real = real;
        this.copies = copies;
        this.loader = loader;
        this.fields = fields;
        this.removedTooltip = removedTooltip;
        this.registerType = registerType;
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

    /** Whether this class is the mod's own (and so can be rebuilt from its jar). */
    public static boolean isMod(Class<?> type) {
        String name = type.getName();
        return type.getClassLoader() != null && !name.startsWith("net.minecraft.") && !name.startsWith("net.minecraftforge.")
            && !name.startsWith("cpw.mods.") && !name.startsWith("java.") && !name.startsWith("javax.");
    }

    // ------------------------------------------------------------------ what it offers

    /** Whether the mod marked its {@code addInformation} client-only, so the loaded class no longer has it. */
    public boolean removedTooltip() {
        return removedTooltip;
    }

    /** The copy of the item or block's own class. */
    public Class<?> top() {
        return copies[0];
    }

    public ClassLoader loader() {
        return loader;
    }

    /** The icon register interface the copies were built against: the game's own where it can be loaded, else a stand-in. */
    public Class<?> registerType() {
        return registerType;
    }

    /**
     * A method of the copy, found by name (the first of {@code names} that exists), or {@code null} when none of the
     * copied classes declares it. A method only the game's own class has does not count: on a server it is gone, and
     * on a client it would read fields of the real object that were never filled.
     */
    public MethodHandle method(MethodType type, String... names) {
        MethodHandles.Lookup lookup = MethodHandles.lookup();
        for (String name : names) {
            // findVirtual resolves just this method (reflection loads every type in every signature of the class, and
            // fails on a mod's optional dependency that is not installed).
            try {
                MethodHandle handle = lookup.findVirtual(copies[0], name, type);
                if (isCopy(lookup.revealDirect(handle).getDeclaringClass())) {
                    return handle;
                }
            } catch (NoSuchMethodException | IllegalAccessException | LinkageError | RuntimeException e) {
                // fall through to the reflective way below
            }
            // Resolving through this class's own loader also fails where the game's client classes exist next to the
            // copy's stand-ins (a development client): the two disagree about the icon register's type.
            for (Class<?> copy : copies) {
                try {
                    Method method = copy.getDeclaredMethod(name, type.parameterArray());
                    if (method.getReturnType() == type.returnType()) {
                        method.setAccessible(true);
                        return lookup.unreflect(method);
                    }
                } catch (NoSuchMethodException | IllegalAccessException | LinkageError | RuntimeException e) {
                    // not declared here
                }
            }
        }
        return null;
    }

    private boolean isCopy(Class<?> type) {
        for (Class<?> copy : copies) {
            if (copy == type) {
                return true;
            }
        }
        return false;
    }

    /** A blank instance of the copy with the fields (and statics) of the real object. */
    public Object instance(Object realObject) throws Throwable {
        Object copy = UNSAFE.allocateInstance(copies[0]);
        Map<Object, Object> done = new IdentityHashMap<Object, Object>();
        for (Pair pair : fields) {
            pair.copy(realObject, copy, this, done);
        }
        return copy;
    }

    /**
     * A value of the real world as the copies expect it. Anything that is not a copied class is shared as it is; an
     * object of a copied inner class (an enum of the item's own, say) becomes the same object of the copy's class.
     */
    Object translate(Object value, Map<Object, Object> done) throws Throwable {
        if (value == null) {
            return null;
        }
        Class<?> type = value.getClass();
        if (type.isArray()) {
            Class<?> element = type.getComponentType();
            if (element.isPrimitive()) {
                return value;
            }
            Class<?> ghostElement = ghostOf(element);
            if (ghostElement == null) {
                ghostElement = element;
            }
            int length = java.lang.reflect.Array.getLength(value);
            Object array = java.lang.reflect.Array.newInstance(ghostElement, length);
            for (int i = 0; i < length; i++) {
                Object item = java.lang.reflect.Array.get(value, i);
                if (item != null && (ghostElement.isArray() || ghostOf(item.getClass()) != null)) {
                    item = translate(item, done);
                }
                java.lang.reflect.Array.set(array, i, item);
            }
            return array;
        }
        Class<?> ghost = ghostOf(type);
        if (ghost == null) {
            return value;
        }
        Object known = done.get(value);
        if (known != null) {
            return known;
        }
        if (value instanceof Enum) {
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object constant = Enum.valueOf((Class) ghost, ((Enum<?>) value).name());
            done.put(value, constant);
            return constant;
        }
        Object copy = UNSAFE.allocateInstance(ghost);
        done.put(value, copy);
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            Class<?> target = ghostOf(c) != null ? ghostOf(c) : c;
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) {
                    continue;
                }
                try {
                    Field g = target.getDeclaredField(f.getName());
                    f.setAccessible(true);
                    g.setAccessible(true);
                    g.set(copy, translate(f.get(value), done));
                } catch (NoSuchFieldException | IllegalArgumentException e) {
                    // not in the copy
                }
            }
        }
        return copy;
    }

    /** The copy of a real class, or null when it was not copied (so objects of it are shared). */
    private Class<?> ghostOf(Class<?> type) {
        while (type.isArray()) {
            type = type.getComponentType();
        }
        if (type.getClassLoader() == loader || !classNames.contains(type.getName())) {
            return null;
        }
        try {
            return Class.forName(type.getName(), false, loader);
        } catch (ClassNotFoundException | LinkageError e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ building

    /**
     * Rebuilds a class and the mod classes above it, or returns {@code null} when {@code type} is not a mod class.
     * Fails (with a reason) for anything that cannot be rebuilt.
     */
    public static Ghost of(Class<?> type) throws Throwable {
        if (UNSAFE == null) {
            throw new IllegalStateException("no way to make a blank instance on this Java");
        }
        List<Class<?>> chain = new ArrayList<Class<?>>();
        for (Class<?> c = type; c != null && isMod(c); c = c.getSuperclass()) {
            chain.add(c);
        }
        if (chain.isEmpty()) {
            return null;
        }
        Map<String, ClassNode> nodes = new LinkedHashMap<String, ClassNode>();
        boolean removed = false;
        for (Class<?> c : chain) {
            ClassNode node = read(c);
            nodes.put(c.getName(), node);
            for (MethodNode m : node.methods) {
                if (isTooltipMethod(m) && clientOnly(m)) {
                    removed = true;
                }
            }
        }

        // Where the game's own icon register can be loaded (a development client, and some server setups) it is used as
        // it is: a second interface of the same name would disagree with it. Otherwise a stand-in takes its place.
        Class<?> gameRegister = null;
        try {
            gameRegister = Class.forName(REGISTER_INTERNAL.replace('/', '.'), false, type.getClassLoader());
        } catch (ClassNotFoundException | LinkageError e) {
            // a server without client classes
        }

        Map<String, byte[]> classes = new java.util.concurrent.ConcurrentHashMap<String, byte[]>();
        for (ClassNode node : nodes.values()) {
            rebuild(node, nodes, false);
            classes.put(node.name.replace('/', '.'), write(node));
        }
        // Inner and anonymous classes belong with their outer class: they reach its private members, which only works
        // from the same class loader.
        Map<String, ClassNode> inner = new LinkedHashMap<String, ClassNode>();
        List<ClassNode> queue = new ArrayList<ClassNode>(nodes.values());
        while (!queue.isEmpty()) {
            ClassNode outer = queue.remove(0);
            for (InnerClassNode ic : outer.innerClasses) {
                if (ic.name.startsWith(outer.name + "$") && !inner.containsKey(ic.name) && !nodes.containsKey(ic.name.replace('/', '.'))) {
                    try (InputStream in = type.getClassLoader().getResourceAsStream(ic.name + ".class")) {
                        if (in != null) {
                            ClassNode node = new ClassNode();
                            new ClassReader(in).accept(node, 0);
                            rebuild(node, nodes, true);
                            inner.put(ic.name, node);
                            classes.put(node.name.replace('/', '.'), write(node));
                            queue.add(node);
                        }
                    }
                }
            }
        }
        addHelpers(type.getClassLoader(), nodes, inner, classes);
        classes.put(REGISTER_INTERNAL.replace('/', '.'), IconRegister.interfaceBytes());
        ClassLoader loader = new CopyLoader(type.getClassLoader(), classes);
        Class<?>[] real = chain.toArray(new Class<?>[0]);
        Class<?>[] copies = new Class<?>[real.length];
        for (int i = 0; i < copies.length; i++) {
            copies[i] = Class.forName(real[i].getName(), false, loader);
        }
        Class<?> registerType = Class.forName(REGISTER_INTERNAL.replace('/', '.'), false, loader);

        List<Pair> pairs = new ArrayList<Pair>();
        for (int i = 0; i < copies.length; i++) {
            for (Field f : real[i].getDeclaredFields()) {
                try {
                    pairs.add(new Pair(f, copies[i].getDeclaredField(f.getName())));
                } catch (NoSuchFieldException e) {
                    // dropped because its type is client-only
                }
            }
        }
        for (Class<?> c = real[real.length - 1].getSuperclass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) { // the game's own part of the object (name, stack size...)
                if (!Modifier.isStatic(f.getModifiers())) {
                    pairs.add(new Pair(f, f));
                }
            }
        }
        return new Ghost(real, copies, loader, pairs, removed, registerType, classes.keySet());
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

        void copy(Object realObject, Object copy, Ghost ghost, Map<Object, Object> done) throws Throwable {
            try {
                if (Modifier.isStatic(to.getModifiers())) {
                    Object value = ghost.translate(from.get(null), done);
                    if (Modifier.isFinal(to.getModifiers())) {
                        putStatic(to, value);
                    } else {
                        to.set(null, value);
                    }
                } else {
                    to.set(copy, ghost.translate(from.get(realObject), done));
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

    // ------------------------------------------------------------------ reading and rebuilding classes

    /**
     * Other mod classes the copies call methods of that the mod marked client-only (a helper that registers textures,
     * say) have lost those methods on a server, so they are rebuilt as well. Bounded, in case a mod is all helpers.
     */
    private static void addHelpers(ClassLoader source, Map<String, ClassNode> chain, Map<String, ClassNode> inner,
                                   Map<String, byte[]> classes) {
        Map<String, ClassNode> known = new HashMap<String, ClassNode>(chain);
        for (ClassNode node : inner.values()) {
            known.put(node.name.replace('/', '.'), node);
        }
        List<ClassNode> work = new ArrayList<ClassNode>(known.values());
        java.util.Set<String> checked = new java.util.HashSet<String>();
        int added = 0;
        while (!work.isEmpty() && added < 48) {
            ClassNode node = work.remove(work.size() - 1);
            for (MethodNode method : node.methods) {
                for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                    if (!(insn instanceof MethodInsnNode)) {
                        continue;
                    }
                    MethodInsnNode call = (MethodInsnNode) insn;
                    String owner = call.owner.replace('/', '.');
                    if (call.owner.startsWith("[") || known.containsKey(owner) || !checked.add(call.owner + "." + call.name + call.desc)
                        || call.owner.startsWith("gregtech/api/enums/Textures") || call.owner.startsWith("gregtech/api/interfaces/")
                        || call.owner.startsWith("net/minecraft/") || call.owner.startsWith("java/")
                        || call.owner.startsWith("javax/") || call.owner.startsWith("cpw/mods/")
                        || call.owner.startsWith("net/minecraftforge/") || mentionsClient(call.owner)) {
                        continue;
                    }
                    try (InputStream in = source.getResourceAsStream(call.owner + ".class")) {
                        if (in == null) {
                            continue;
                        }
                        ClassNode other = new ClassNode();
                        new ClassReader(in).accept(other, 0);
                        boolean removed = false;
                        for (MethodNode m : other.methods) {
                            if (m.name.equals(call.name) && m.desc.equals(call.desc) && clientOnly(m)) {
                                removed = true;
                            }
                        }
                        // A method that takes the icon register can only be called with the copy's own register type
                        // (the game's real one, or the stand-in), so its class is rebuilt to agree with the caller.
                        if (removed || call.desc.contains(REGISTER_INTERNAL)
                            || call.owner.equals("forestry/core/render/TextureManager")) {
                            rebuild(other, known, true);
                            known.put(owner, other);
                            classes.put(owner, write(other));
                            work.add(other);
                            added++;
                            added += addSupers(source, other, known, classes);
                        }
                    } catch (IOException | RuntimeException e) {
                        // not a class we can look at: it is simply left alone
                    }
                }
            }
        }
    }

    /**
     * The super classes and interfaces of a rebuilt helper come with it: one that is package-private is only reachable
     * from a class in the same package of the same class loader.
     */
    private static int addSupers(ClassLoader source, ClassNode node, Map<String, ClassNode> known, Map<String, byte[]> classes) {
        int added = 0;
        List<String> parents = new ArrayList<String>();
        if (node.superName != null) {
            parents.add(node.superName);
        }
        if (node.interfaces != null) {
            parents.addAll(node.interfaces);
        }
        for (String parent : parents) {
            String name = parent.replace('/', '.');
            if (known.containsKey(name) || parent.startsWith("net/minecraft/") || parent.startsWith("java/")
                || parent.startsWith("gregtech/api/interfaces/")
                || parent.startsWith("javax/") || parent.startsWith("cpw/mods/") || parent.startsWith("net/minecraftforge/")
                || mentionsClient(parent)) {
                continue;
            }
            try (InputStream in = source.getResourceAsStream(parent + ".class")) {
                if (in == null) {
                    continue;
                }
                ClassNode other = new ClassNode();
                new ClassReader(in).accept(other, 0);
                rebuild(other, known, true);
                known.put(name, other);
                classes.put(name, write(other));
                added += 1 + addSupers(source, other, known, classes);
            } catch (IOException | RuntimeException e) {
                // left as the real class
            }
        }
        return added;
    }

    private static byte[] write(ClassNode node) {
        ClassWriter writer = new ClassWriter(0);
        node.accept(writer);
        return writer.toByteArray();
    }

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
        if (!TOOLTIP_DESCRIPTOR.equals(method.desc)) {
            return false;
        }
        for (String name : TOOLTIP_NAMES) {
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

    /**
     * Makes a class safe to load on a server: nothing that needs a client, and (for the copies of classes that really
     * exist) no static initialiser, whose work the real class already did.
     */
    private static void rebuild(ClassNode node, Map<String, ClassNode> chain, boolean keepClinit) {
        for (MethodNode method : node.methods) {
            stubKeyboard(method);
        }
        for (Iterator<MethodNode> it = node.methods.iterator(); it.hasNext(); ) {
            MethodNode method = it.next();
            if (method.name.equals("<clinit>")) {
                if (!keepClinit) {
                    it.remove();
                } else if (touchesClient(method)) {
                    it.remove();
                } else {
                    rewrite(method, chain);
                }
            } else if (isTooltipMethod(method)) {
                skipGameSuperCalls(method, chain);
                rewrite(method, chain);
            } else if (touchesClient(method)) {
                it.remove();
            } else {
                rewrite(method, chain);
            }
        }
        for (Iterator<FieldNode> it = node.fields.iterator(); it.hasNext(); ) {
            if (mentionsClient(it.next().desc)) {
                it.remove();
            }
        }
    }

    /**
     * A server has no keyboard: asking whether shift or control is held is answered "no", which is what a player who
     * is not holding them sees in the tooltip. (Without this a mod's whole tooltip would be lost to one such check.)
     */
    private static void stubKeyboard(MethodNode method) {
        List<MethodInsnNode> calls = new ArrayList<MethodInsnNode>();
        for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) insn;
                if (call.getOpcode() != Opcodes.INVOKESTATIC) {
                    continue;
                }
                boolean screen = call.owner.equals("net/minecraft/client/gui/GuiScreen") && call.desc.equals("()Z")
                    && (call.name.equals("func_146271_m") || call.name.equals("func_146272_n")
                    || call.name.equals("isCtrlKeyDown") || call.name.equals("isShiftKeyDown"));
                boolean key = (call.owner.equals("org/lwjgl/input/Keyboard") || call.owner.equals("org/lwjglx/input/Keyboard"))
                    && call.name.equals("isKeyDown") && call.desc.equals("(I)Z");
                if (screen || key) {
                    calls.add(call);
                }
            }
        }
        for (MethodInsnNode call : calls) {
            InsnList code = new InsnList();
            if (call.desc.equals("(I)Z")) {
                code.add(new InsnNode(Opcodes.POP));
            }
            code.add(new InsnNode(Opcodes.ICONST_0));
            method.instructions.insertBefore(call, code);
            method.instructions.remove(call);
        }
    }

    private static void rewrite(MethodNode method, Map<String, ClassNode> chain) {
        redirectIconFields(method, chain);
        replaceGameCalls(method, chain);
        delegateBlockIcons(method, chain);
        redirectIconContainers(method);
        redirectGregTechFactories(method);
        redirectForestryTextureManager(method);
        stubColorizers(method);
    }

    /** Forestry's copied texture manager keeps its registrations local to the replay. */
    private static void redirectForestryTextureManager(MethodNode method) {
        for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; ) {
            AbstractInsnNode next = insn.getNext();
            if (insn instanceof FieldInsnNode) {
                FieldInsnNode field = (FieldInsnNode) insn;
                if (field.owner.equals("forestry/api/core/ForestryAPI") && field.name.equals("textureManager")
                    && field.desc.equals("Lforestry/api/core/ITextureManager;")) {
                    if (insn.getOpcode() == Opcodes.PUTSTATIC) {
                        method.instructions.set(insn, new InsnNode(Opcodes.POP));
                    } else if (insn.getOpcode() == Opcodes.GETSTATIC) {
                        method.instructions.set(insn, new MethodInsnNode(Opcodes.INVOKESTATIC,
                            "forestry/core/render/TextureManager", "getInstance", "()Lforestry/core/render/TextureManager;", false));
                    }
                }
            }
            insn = next;
        }
    }

    /**
     * GregTech makes its icon containers through factories on its {@code Textures} classes, which register textures with
     * the client. Their answers are made here instead, as containers that only know their names.
     */
    private static void redirectGregTechFactories(MethodNode method) {
        List<MethodInsnNode> calls = new ArrayList<MethodInsnNode>();
        for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) insn;
                if (call.getOpcode() == Opcodes.INVOKESTATIC
                    && (call.owner.equals("gregtech/api/enums/Textures$ItemIcons")
                    || call.owner.equals("gregtech/api/enums/Textures$BlockIcons"))
                    && call.desc.endsWith(")Lgregtech/api/interfaces/IIconContainer;")
                    && gregTechFactory(call) != null) {
                    calls.add(call);
                }
            }
        }
        for (MethodInsnNode call : calls) {
            method.instructions.insertBefore(call, slots(gregTechFactory(call),
                call.desc.replace(")Lgregtech/api/interfaces/IIconContainer;", ")Ljava/lang/Object;")
                    .replace("Lnet/minecraft/client/renderer/texture/IIconRegister;", "Ljava/lang/Object;")));
            method.instructions.insertBefore(call, new TypeInsnNode(Opcodes.CHECKCAST, "gregtech/api/interfaces/IIconContainer"));
            method.instructions.remove(call);
        }
    }

    /** The helper in {@link IconSlots} that stands in for a GregTech factory method, or null when there is none. */
    private static String gregTechFactory(MethodInsnNode call) {
        boolean blocks = call.owner.endsWith("BlockIcons");
        String args = call.desc.substring(0, call.desc.indexOf(')') + 1);
        String s = "Ljava/lang/String;";
        String r = "Lnet/minecraft/client/renderer/texture/IIconRegister;";
        if (call.name.equals("textureSet") && args.equals("(" + s + s + s + ")")) {
            return blocks ? "gtBlockTextureSet" : "gtItemTextureSet";
        }
        if (call.name.equals("textureSetWithRegister") && args.equals("(" + s + s + s + r + ")")) {
            return blocks ? "gtBlockTextureSetWithRegister" : "gtItemTextureSetWithRegister";
        }
        if (call.name.equals("custom") && args.equals("(" + s + s + ")") && !blocks) {
            return "gtItemCustom";
        }
        return null;
    }

    /** The grass and foliage colours are a client thing; the inventory colours stand in for them. */
    private static void stubColorizers(MethodNode method) {
        List<MethodInsnNode> calls = new ArrayList<MethodInsnNode>();
        for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) insn;
                if (call.getOpcode() == Opcodes.INVOKESTATIC && call.desc.endsWith(")I")
                    && (call.owner.equals("net/minecraft/world/ColorizerGrass")
                    || call.owner.equals("net/minecraft/world/ColorizerFoliage"))) {
                    calls.add(call);
                }
            }
        }
        for (MethodInsnNode call : calls) {
            int color;
            if (call.owner.endsWith("ColorizerGrass")) {
                color = 0x7CBD6B;
            } else if (call.name.equals("func_77466_a") || call.name.equals("getFoliageColorPine")) {
                color = 0x619961;
            } else if (call.name.equals("func_77469_b") || call.name.equals("getFoliageColorBirch")) {
                color = 0x80A755;
            } else {
                color = 0x48B518;
            }
            InsnList code = new InsnList();
            for (Type argument : Type.getArgumentTypes(call.desc)) {
                code.add(new InsnNode(argument.getSize() == 2 ? Opcodes.POP2 : Opcodes.POP));
            }
            code.add(new LdcInsnNode(Integer.valueOf(color)));
            method.instructions.insertBefore(call, code);
            method.instructions.remove(call);
        }
    }

    /** Whether the named class or one of the copied classes above it declares a method. */
    private static boolean declaresMethod(Map<String, ClassNode> chain, String owner, String name, String desc) {
        String current = owner;
        while (current != null) {
            ClassNode node = chain.get(current.replace('/', '.'));
            if (node == null) {
                return false; // the game's own class
            }
            for (MethodNode m : node.methods) {
                if (m.name.equals(name) && m.desc.equals(desc)) {
                    return true;
                }
            }
            current = node.superName;
        }
        return false;
    }

    /**
     * GregTech keeps a picture's textures in an {@code IIconContainer} whose {@code getIcon()} and
     * {@code getOverlayIcon()} are client-only (gone from a server): they are asked of {@link IconSlots} instead,
     * which reads the names out of the container.
     */
    private static void redirectIconContainers(MethodNode method) {
        List<MethodInsnNode> calls = new ArrayList<MethodInsnNode>();
        for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) insn;
                if ((call.getOpcode() == Opcodes.INVOKEINTERFACE || call.getOpcode() == Opcodes.INVOKEVIRTUAL)
                    && call.owner.endsWith("/IIconContainer") && call.desc.equals("()" + ICON_DESCRIPTOR)
                    && (call.name.equals("getIcon") || call.name.equals("getOverlayIcon"))) {
                    calls.add(call);
                }
            }
        }
        for (MethodInsnNode call : calls) {
            method.instructions.insertBefore(call, slots(call.name.equals("getIcon") ? "containerIcon" : "containerOverlay",
                "(Ljava/lang/Object;)" + ICON_DESCRIPTOR));
            method.instructions.remove(call);
        }
    }

    /**
     * {@code someOtherBlock.getIcon(side, meta)} is asked of that block's own copy (or the table of a vanilla block),
     * because the real method is gone from a server.
     */
    private static void delegateBlockIcons(MethodNode method, Map<String, ClassNode> chain) {
        List<MethodInsnNode> calls = new ArrayList<MethodInsnNode>();
        for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) insn;
                if (call.getOpcode() == Opcodes.INVOKEVIRTUAL && "(II)Lnet/minecraft/util/IIcon;".equals(call.desc)
                    && (call.name.equals("func_149691_a") || call.name.equals("getIcon"))
                    && !chain.containsKey(call.owner.replace('/', '.')) && !call.owner.contains("$")) {
                    calls.add(call);
                }
            }
        }
        for (MethodInsnNode call : calls) {
            method.instructions.insertBefore(call, slots("blockIcon", "(Ljava/lang/Object;II)" + ICON_DESCRIPTOR));
            method.instructions.remove(call);
        }
        // getBlockTextureFromSide(side) of another block is its getIcon(side, 0)
        List<MethodInsnNode> sides = new ArrayList<MethodInsnNode>();
        for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) insn;
                if (call.getOpcode() == Opcodes.INVOKEVIRTUAL && "(I)Lnet/minecraft/util/IIcon;".equals(call.desc)
                    && (call.name.equals("func_149733_h") || call.name.equals("getBlockTextureFromSide"))
                    && !chain.containsKey(call.owner.replace('/', '.')) && !call.owner.contains("$")) {
                    sides.add(call);
                }
            }
        }
        for (MethodInsnNode call : sides) {
            method.instructions.insertBefore(call, new InsnNode(Opcodes.ICONST_0));
            method.instructions.insertBefore(call, slots("blockIcon", "(Ljava/lang/Object;II)" + ICON_DESCRIPTOR));
            method.instructions.remove(call);
        }
    }

    /**
     * Calls to the game's own client methods that a server no longer has (what an item or block does when its mod
     * does not override them) are replaced by what they do: hand back the stored icon, say "white", and so on.
     */
    private static void replaceGameCalls(MethodNode method, Map<String, ClassNode> chain) {
        List<MethodInsnNode> calls = new ArrayList<MethodInsnNode>();
        for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) insn;
                boolean game = call.owner.startsWith("net/minecraft/item/") || call.owner.startsWith("net/minecraft/block/");
                boolean copy = chain.containsKey(call.owner.replace('/', '.'));
                // A super call into the game's class, or a call to a method of the copy's own classes that none of
                // them declares (so it would end up in the game's class, where a server has lost it).
                if ((call.getOpcode() == Opcodes.INVOKESPECIAL && game)
                    || ((call.getOpcode() == Opcodes.INVOKESPECIAL || call.getOpcode() == Opcodes.INVOKEVIRTUAL) && copy
                    && !declaresMethod(chain, call.owner, call.name, call.desc))) {
                    calls.add(call);
                }
            }
        }
        for (MethodInsnNode call : calls) {
            String name = call.name;
            String desc = call.desc;
            // which game class the method belongs to follows from its name
            boolean item = !(name.equals("func_149691_a") || name.equals("func_149741_i") || name.equals("func_149651_a")
                || name.equals("func_149733_h") || name.equals("func_149641_N") || name.equals("registerBlockIcons")
                || name.equals("getRenderColor") || name.equals("getBlockTextureFromSide") || name.equals("getTextureName")
                || (name.equals("getIcon") && desc.equals("(II)Lnet/minecraft/util/IIcon;")));
            InsnList code = new InsnList();
            if (desc.equals("(I)Lnet/minecraft/util/IIcon;") && !item
                && (name.equals("func_149733_h") || name.equals("getBlockTextureFromSide"))) {
                code.add(new InsnNode(Opcodes.ICONST_0));
                code.add(slots("blockIcon", "(Ljava/lang/Object;II)" + ICON_DESCRIPTOR));
            } else if (desc.equals("()Ljava/lang/String;") && !item
                && (name.equals("func_149641_N") || name.equals("getTextureName"))) {
                code.add(slots("blockTextureName", "(Ljava/lang/Object;)Ljava/lang/String;"));
            } else if (desc.equals("()Ljava/lang/String;") && item
                && (name.equals("func_111208_A") || name.equals("getIconString"))) {
                code.add(slots("itemIconString", "(Ljava/lang/Object;)Ljava/lang/String;"));
            } else if (desc.equals("(II)Lnet/minecraft/util/IIcon;") && (name.equals("func_149691_a") || name.equals("getIcon")) && !item) {
                code.add(new InsnNode(Opcodes.POP));
                code.add(new InsnNode(Opcodes.POP));
                code.add(slots("getBlock", "(Ljava/lang/Object;)" + ICON_DESCRIPTOR));
            } else if (desc.equals("(I)I") && (name.equals("func_149741_i") || name.equals("getRenderColor")) && !item) {
                code.add(new InsnNode(Opcodes.POP));
                code.add(new InsnNode(Opcodes.POP));
                code.add(new LdcInsnNode(Integer.valueOf(0xFFFFFF)));
            } else if (desc.equals("(Lnet/minecraft/client/renderer/texture/IIconRegister;)V") && !item
                && (name.equals("func_149651_a") || name.equals("registerBlockIcons"))) {
                code.add(slots("defaultBlockRegister", "(Ljava/lang/Object;Ljava/lang/Object;)V"));
            } else if (item && desc.equals("(I)Lnet/minecraft/util/IIcon;")
                && (name.equals("func_77617_a") || name.equals("getIconFromDamage"))) {
                code.add(new InsnNode(Opcodes.POP));
                code.add(slots("getItem", "(Ljava/lang/Object;)" + ICON_DESCRIPTOR));
            } else if (item && desc.equals("(Lnet/minecraft/item/ItemStack;)Lnet/minecraft/util/IIcon;")
                && (name.equals("func_77650_f") || name.equals("getIconIndex"))) {
                code.add(new InsnNode(Opcodes.POP));
                code.add(slots("getItem", "(Ljava/lang/Object;)" + ICON_DESCRIPTOR));
            } else if (item && desc.equals("(II)Lnet/minecraft/util/IIcon;")
                && (name.equals("func_77618_c") || name.equals("getIconFromDamageForRenderPass"))) {
                code.add(new InsnNode(Opcodes.POP));
                code.add(new InsnNode(Opcodes.POP));
                code.add(slots("getItem", "(Ljava/lang/Object;)" + ICON_DESCRIPTOR));
            } else if (item && desc.equals("(Lnet/minecraft/item/ItemStack;I)I")
                && (name.equals("func_82790_a") || name.equals("getColorFromItemStack"))) {
                code.add(new InsnNode(Opcodes.POP));
                code.add(new InsnNode(Opcodes.POP));
                code.add(new InsnNode(Opcodes.POP));
                code.add(new LdcInsnNode(Integer.valueOf(0xFFFFFF)));
            } else if (item && desc.equals("()Z") && (name.equals("func_77623_v") || name.equals("requiresMultipleRenderPasses"))) {
                code.add(new InsnNode(Opcodes.POP));
                code.add(new InsnNode(Opcodes.ICONST_0));
            } else if (item && desc.equals("(Lnet/minecraft/client/renderer/texture/IIconRegister;)V")
                && (name.equals("func_94581_a") || name.equals("registerIcons"))) {
                code.add(slots("defaultItemRegister", "(Ljava/lang/Object;Ljava/lang/Object;)V"));
            } else {
                continue;
            }
            method.instructions.insertBefore(call, code);
            method.instructions.remove(call);
        }
    }

    private static MethodInsnNode slots(String name, String desc) {
        return new MethodInsnNode(Opcodes.INVOKESTATIC, SLOTS, name, desc, false);
    }

    /**
     * {@code super.addInformation(...)} that ends up in the game's own method (empty, and gone from a server): five
     * values to throw away. The call names the immediate super class, so it only counts when no class of the copy
     * between there and the game declares the method.
     */
    private static void skipGameSuperCalls(MethodNode method, Map<String, ClassNode> chain) {
        List<MethodInsnNode> calls = new ArrayList<MethodInsnNode>();
        for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) insn;
                if (call.getOpcode() == Opcodes.INVOKESPECIAL && TOOLTIP_DESCRIPTOR.equals(call.desc)
                    && (TOOLTIP_NAMES[0].equals(call.name) || TOOLTIP_NAMES[1].equals(call.name))
                    && !declaredBelow(chain, call.owner, call.name)) {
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

    /** Whether the named class or one of the copied classes above it declares the tooltip method. */
    private static boolean declaredBelow(Map<String, ClassNode> chain, String owner, String name) {
        String current = owner;
        while (current != null) {
            ClassNode node = chain.get(current.replace('/', '.'));
            if (node == null) {
                return false; // the game's own class
            }
            for (MethodNode m : node.methods) {
                if (m.name.equals(name) && TOOLTIP_DESCRIPTOR.equals(m.desc)) {
                    return true;
                }
            }
            current = node.superName;
        }
        return false;
    }

    /**
     * Reads and writes of the game's {@code itemIcon} / {@code blockIcon} become calls into {@link IconSlots}, because
     * those fields exist only on a client. (A mod class that declares a field of the same name keeps using its own.)
     */
    private static void redirectIconFields(MethodNode method, Map<String, ClassNode> chain) {
        List<FieldInsnNode> hits = new ArrayList<FieldInsnNode>();
        for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn instanceof FieldInsnNode) {
                FieldInsnNode field = (FieldInsnNode) insn;
                if (ICON_DESCRIPTOR.equals(field.desc) && iconSlotKind(field.name) != null
                    && (field.getOpcode() == Opcodes.GETFIELD || field.getOpcode() == Opcodes.PUTFIELD)
                    && !declares(chain, field.owner, field.name)) {
                    hits.add(field);
                }
            }
        }
        for (FieldInsnNode hit : hits) {
            String kind = iconSlotKind(hit.name);
            boolean read = hit.getOpcode() == Opcodes.GETFIELD;
            MethodInsnNode call = new MethodInsnNode(Opcodes.INVOKESTATIC, SLOTS, (read ? "get" : "put") + kind,
                read ? "(Ljava/lang/Object;)" + ICON_DESCRIPTOR : "(Ljava/lang/Object;" + ICON_DESCRIPTOR + ")V", false);
            method.instructions.insertBefore(hit, call);
            method.instructions.remove(hit);
        }
    }

    private static String iconSlotKind(String field) {
        if (field.equals("itemIcon") || field.equals("field_77791_bV")) {
            return "Item";
        }
        if (field.equals("blockIcon") || field.equals("field_149761_L")) {
            return "Block";
        }
        return null;
    }

    private static boolean declares(Map<String, ClassNode> chain, String owner, String field) {
        ClassNode node = chain.get(owner.replace('/', '.'));
        if (node != null) {
            for (FieldNode f : node.fields) {
                if (f.name.equals(field)) {
                    return true;
                }
            }
        }
        return false;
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

    /** The icon register is the one client class a copy may use: it is replaced by {@link IconRegister}'s own interface. */
    private static boolean mentionsClient(String name) {
        for (String client : CLIENT) {
            int at = name.indexOf(client);
            while (at >= 0) {
                if (!name.startsWith(REGISTER_INTERNAL, at)) {
                    return true;
                }
                at = name.indexOf(client, at + 1);
            }
        }
        return false;
    }

    /**
     * Loads the rebuilt classes under their own names. A mod class the server cannot load (because the mod marked the
     * whole class client-only, which FML refuses on a server) is rebuilt on the spot from its jar; everything else
     * comes from the mod's loader as usual.
     */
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
                    if (name.equals(REGISTER_INTERNAL.replace('/', '.'))) {
                        // the game's own register wherever it can be loaded; the stand-in only where it cannot
                        try {
                            return super.loadClass(name, resolve);
                        } catch (ClassNotFoundException | LinkageError e) {
                            // use the stand-in below
                        }
                    } else if (bytes == null && isInnerOfCopy(name)) {
                        bytes = onDemand(name);
                    }
                    if (bytes == null) {
                        try {
                            return super.loadClass(name, resolve);
                        } catch (ClassNotFoundException | LinkageError e) {
                            bytes = onDemand(name);
                            if (bytes == null) {
                                throw e;
                            }
                        }
                    }
                    loaded = defineClass(name, bytes, 0, bytes.length);
                }
                if (resolve) {
                    resolveClass(loaded);
                }
                return loaded;
            }
        }

        /** An inner class of a class that was copied belongs with its copy (it reaches the outer class's private members). */
        private boolean isInnerOfCopy(String name) {
            int dollar = name.indexOf('$');
            while (dollar > 0) {
                if (classes.containsKey(name.substring(0, dollar))) {
                    return true;
                }
                dollar = name.indexOf('$', dollar + 1);
            }
            return false;
        }

        /** The rebuilt bytes of a mod class that has no loadable original, or null when there is nothing to rebuild. */
        private byte[] onDemand(String name) {
            String internal = name.replace('.', '/');
            if (name.startsWith("net.minecraft.") || name.startsWith("java.") || name.startsWith("javax.")
                || name.startsWith("cpw.mods.") || name.startsWith("net.minecraftforge.") || name.startsWith("org.lwjgl.")
                || mentionsClient(internal)) {
                return null;
            }
            try (InputStream in = getParent().getResourceAsStream(internal + ".class")) {
                if (in == null) {
                    return null;
                }
                ClassNode node = new ClassNode();
                new ClassReader(in).accept(node, 0);
                rebuild(node, new HashMap<String, ClassNode>(), true);
                byte[] bytes = write(node);
                classes.put(name, bytes);
                return bytes;
            } catch (IOException | RuntimeException e) {
                return null;
            }
        }
    }
}
