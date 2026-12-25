package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.assets.AssetSource;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Adds the textures that mods paint when the client starts, and that therefore exist in no file: the Tinkers'
 * Construct materials of ExtraUtilities, Avaritia and Blood Arsenal. Each is a client resource pack that makes
 * {@code <material>_<part>.png} out of the part's blank, iron or stone picture.
 *
 * <p>The mod's own painting method does the work. Its class cannot be loaded on a server (it is a client resource
 * pack), so the method, and what it calls, are moved into a class of their own that holds only the painting.
 */
public final class PaintedTextures implements AssetSource {

    private static final String PARTS = "assets/tinker/textures/items/";
    private static final String PAINT = "modifyImage(Ljava/awt/image/BufferedImage;)Ljava/awt/image/BufferedImage;";
    /** The pictures a painter loads for itself through the client, by the name of the field it keeps them in. */
    private static final Map<String, String> OWN_PICTURES = new LinkedHashMap<String, String>();
    /** The painter's class by the material it paints. */
    private static final Map<String, String> PAINTERS = new LinkedHashMap<String, String>();

    static {
        String extraUtilities = "com.rwtema.extrautils.modintegration.TConTextureResourcePack";
        PAINTERS.put("bedrockium", extraUtilities + "Bedrockium");
        PAINTERS.put("magicwood", extraUtilities + "MagicWood");
        PAINTERS.put("unstableingot", extraUtilities + "UnstableIngot");
        PAINTERS.put("bloodinfusediron", "com.arc.bloodarsenal.common.tinkers.TextureResourcePackBloodInfusedIron");
        PAINTERS.put("avaritia_neutronium", "fox.spiteful.avaritia.compat.ticon.NeutroniumIcons");
        PAINTERS.put("avaritia_infinitymetal", "fox.spiteful.avaritia.compat.ticon.InfinityIcons");
        OWN_PICTURES.put("bedrockImage", "assets/minecraft/textures/blocks/bedrock.png");
        OWN_PICTURES.put("infinityImage", "assets/avaritia/textures/items/ticoninfinity.png");
    }

    private final AssetSource files;
    private final ClassLoader mods;
    private final Map<String, Optional<byte[]>> painted = new ConcurrentHashMap<String, Optional<byte[]>>();
    private final Map<String, Optional<Painter>> painters = new ConcurrentHashMap<String, Optional<Painter>>();

    public PaintedTextures(AssetSource files, ClassLoader mods) {
        this.files = files;
        this.mods = mods;
    }

    /** Whether an installed mod paints the pictures of this material, named as the texture files are. */
    static boolean paints(String material, ClassLoader mods) {
        String painter = PAINTERS.get(material);
        return painter != null && mods.getResource(painter.replace('.', '/') + ".class") != null;
    }

    @Override
    public Optional<byte[]> read(String path) {
        Optional<byte[]> file = files.read(path);
        String material = file.isPresent() ? null : material(path);
        if (material == null) {
            return file;
        }
        Optional<byte[]> known = painted.get(path);
        if (known == null) {
            known = paint(path, material);
            painted.put(path, known);
        }
        return known;
    }

    @Override
    public Optional<byte[]> read(String path, int limit) {
        return material(path) == null ? files.read(path, limit) : AssetSource.super.read(path, limit);
    }

    /** The painted material a path is a picture of, or null. */
    private static String material(String path) {
        if (!path.startsWith(PARTS) || !path.endsWith(".png")) {
            return null;
        }
        String file = path.substring(path.lastIndexOf('/') + 1);
        for (String material : PAINTERS.keySet()) {
            if (file.startsWith(material + "_")) {
                return material;
            }
        }
        return null;
    }

    private Optional<byte[]> paint(String path, String material) {
        Optional<Painter> painter = painters.get(material);
        if (painter == null) {
            painter = load(material);
            painters.put(material, painter);
        }
        if (!painter.isPresent()) {
            return Optional.empty();
        }
        // The blank part, or the iron or stone one where the part has no blank, as the mods' packs choose it.
        for (String instead : new String[]{"", "iron", "stone"}) {
            Optional<byte[]> base = files.read(path.replace(material, instead));
            if (base.isPresent()) {
                try {
                    BufferedImage out = painter.get().paint(ImageIO.read(new ByteArrayInputStream(base.get())));
                    ByteArrayOutputStream png = new ByteArrayOutputStream();
                    ImageIO.write(out, "png", png);
                    return Optional.of(png.toByteArray());
                } catch (Throwable e) {
                    return Optional.empty();
                }
            }
        }
        return Optional.empty();
    }

    // ------------------------------------------------------------------ moving the painting into a class of its own

    private static final class Painter {
        private final Object self;
        private final Method method;

        Painter(Object self, Method method) {
            this.self = self;
            this.method = method;
        }

        synchronized BufferedImage paint(BufferedImage image) throws ReflectiveOperationException {
            return (BufferedImage) method.invoke(self, image);
        }
    }

    private static final class Definer extends ClassLoader {
        Definer(ClassLoader parent) {
            super(parent);
        }

        Class<?> define(byte[] code) {
            return defineClass(null, code, 0, code.length);
        }
    }

    private Optional<Painter> load(String material) {
        try {
            ClassNode own = node(PAINTERS.get(material).replace('.', '/'));
            ClassNode base = node(own.superName);
            Class<?> type = new Definer(PaintedTextures.class.getClassLoader()).define(build(own, base));
            Constructor<?> constructor = type.getDeclaredConstructors()[0];
            constructor.setAccessible(true);
            Object self = constructor.getParameterTypes().length == 0 ? constructor.newInstance()
                : constructor.newInstance(material);
            for (Field field : type.getDeclaredFields()) {
                field.setAccessible(true);
                String picture = OWN_PICTURES.get(field.getName());
                if (picture != null) {
                    Optional<byte[]> bytes = files.read(picture);
                    field.set(self, ImageIO.read(new ByteArrayInputStream(bytes.get())));
                } else if (field.getName().equals("colourarray")) {
                    field.set(self, new int[4]);
                }
            }
            Method method = type.getDeclaredMethod("modifyImage", BufferedImage.class);
            method.setAccessible(true);
            return Optional.of(new Painter(self, method));
        } catch (Throwable e) {
            return Optional.empty();
        }
    }

    private ClassNode node(String name) throws IOException {
        InputStream in = mods.getResourceAsStream(name + ".class");
        if (in == null) {
            throw new IOException("no class " + name);
        }
        try {
            ClassNode node = new ClassNode();
            new ClassReader(in).accept(node, 0);
            return node;
        } finally {
            in.close();
        }
    }

    /**
     * A class with the painter's painting method, everything of the painter and of its base class that the method
     * calls, their fields and the painter's own set-up, but no tie to the client.
     */
    @SuppressWarnings("unchecked")
    static byte[] build(ClassNode own, ClassNode base) {
        String name = "dev/robothanzo/discordsync/painted/" + own.name.substring(own.name.lastIndexOf('/') + 1);
        ClassNode out = new ClassNode();
        out.version = own.version;
        out.access = Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER;
        out.name = name;
        out.superName = "java/lang/Object";

        Map<String, MethodNode> methods = new LinkedHashMap<String, MethodNode>();
        List<MethodNode> statics = new ArrayList<MethodNode>();
        MethodNode constructor = null;
        for (ClassNode source : new ClassNode[]{base, own}) {
            for (FieldNode field : (List<FieldNode>) source.fields) {
                // A field of a client class (the pack it reads through) would stop the server listing the fields at all.
                if (!isClient(field.desc)) {
                    out.fields.add(field);
                }
            }
            for (MethodNode method : (List<MethodNode>) source.methods) {
                if (method.name.equals("<clinit>")) {
                    method.name = "setUp" + statics.size();
                    statics.add(method);
                } else if (method.name.equals("<init>")) {
                    constructor = source == own ? method : constructor;
                } else if ((method.access & Opcodes.ACC_ABSTRACT) == 0) {
                    methods.put(method.name + method.desc, method);
                }
            }
        }

        List<MethodNode> kept = new ArrayList<MethodNode>(statics);
        Set<String> seen = new HashSet<String>(Collections.singleton(PAINT));
        List<String> wanted = new ArrayList<String>(Collections.singletonList(PAINT));
        for (int i = 0; i < wanted.size(); i++) {
            MethodNode method = methods.get(wanted.get(i));
            if (method == null) {
                continue;
            }
            if (usesClient(method)) {
                loadedAlready(method, name);
            }
            kept.add(method);
            for (ListIterator<AbstractInsnNode> it = method.instructions.iterator(); it.hasNext(); ) {
                AbstractInsnNode insn = it.next();
                if (insn instanceof MethodInsnNode) {
                    MethodInsnNode call = (MethodInsnNode) insn;
                    if ((call.owner.equals(own.name) || call.owner.equals(base.name))
                        && seen.add(call.name + call.desc)) {
                        wanted.add(call.name + call.desc);
                    }
                }
            }
        }

        if (constructor == null) {
            throw new IllegalStateException("no constructor in " + own.name);
        }
        // The base class is gone: in place of its constructor the object's is called, without the name it was given.
        for (ListIterator<AbstractInsnNode> it = constructor.instructions.iterator(); it.hasNext(); ) {
            AbstractInsnNode insn = it.next();
            if (insn instanceof MethodInsnNode && ((MethodInsnNode) insn).owner.equals(base.name)
                && ((MethodInsnNode) insn).name.equals("<init>")) {
                constructor.instructions.insertBefore(insn, new InsnNode(Opcodes.POP));
                constructor.instructions.set(insn, new MethodInsnNode(Opcodes.INVOKESPECIAL, "java/lang/Object",
                    "<init>", "()V", false));
                break;
            }
        }
        kept.add(constructor);

        MethodNode clinit = new MethodNode(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
        for (MethodNode setUp : statics) {
            clinit.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, name, setUp.name, "()V", false));
        }
        clinit.instructions.add(new InsnNode(Opcodes.RETURN));
        kept.add(clinit);

        for (MethodNode method : kept) {
            rename(method, own.name, base.name, name);
            method.access &= ~Opcodes.ACC_FINAL;
            out.methods.add(method);
        }
        ClassWriter writer = new ClassWriter(0);
        out.accept(writer);
        return writer.toByteArray();
    }

    private static boolean isClient(String text) {
        return text.contains("net/minecraft/client/") || text.contains("cpw/mods/");
    }

    private static boolean usesClient(MethodNode method) {
        for (ListIterator<?> it = method.instructions.iterator(); it.hasNext(); ) {
            Object insn = it.next();
            if (insn instanceof MethodInsnNode && isClient(((MethodInsnNode) insn).owner)
                || insn instanceof FieldInsnNode && isClient(((FieldInsnNode) insn).owner)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Replaces a method that loads a picture through the client when it has none yet: the picture is set beforehand, so
     * what is left is to hand it back.
     */
    private static void loadedAlready(MethodNode method, String owner) {
        InsnList body = new InsnList();
        if (method.desc.endsWith(")V")) {
            body.add(new InsnNode(Opcodes.RETURN));
        } else {
            for (ListIterator<?> it = method.instructions.iterator(); it.hasNext(); ) {
                Object insn = it.next();
                if (insn instanceof FieldInsnNode && ((FieldInsnNode) insn).desc.equals("Ljava/awt/image/BufferedImage;")) {
                    FieldInsnNode field = (FieldInsnNode) insn;
                    boolean isStatic = (method.access & Opcodes.ACC_STATIC) != 0;
                    if (!isStatic) {
                        body.add(new VarInsnNode(Opcodes.ALOAD, 0));
                    }
                    body.add(new FieldInsnNode(isStatic ? Opcodes.GETSTATIC : Opcodes.GETFIELD, owner, field.name,
                        field.desc));
                    body.add(new InsnNode(Opcodes.ARETURN));
                    break;
                }
            }
        }
        method.instructions = body;
        method.tryCatchBlocks.clear();
        method.localVariables = null;
        method.maxStack = 1;
    }

    /** Points every mention of the painter and of its base class at the new class. */
    private static void rename(MethodNode method, String own, String base, String name) {
        method.localVariables = null;
        for (ListIterator<AbstractInsnNode> it = method.instructions.iterator(); it.hasNext(); ) {
            AbstractInsnNode insn = it.next();
            if (insn instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) insn;
                call.owner = renamed(call.owner, own, base, name);
            } else if (insn instanceof FieldInsnNode) {
                FieldInsnNode field = (FieldInsnNode) insn;
                field.owner = renamed(field.owner, own, base, name);
            } else if (insn instanceof TypeInsnNode) {
                TypeInsnNode type = (TypeInsnNode) insn;
                type.desc = renamed(type.desc, own, base, name);
            } else if (insn instanceof FrameNode) {
                renameFrame(((FrameNode) insn).local, own, base, name);
                renameFrame(((FrameNode) insn).stack, own, base, name);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static void renameFrame(List<?> values, String own, String base, String name) {
        if (values == null) {
            return;
        }
        List<Object> entries = (List<Object>) values;
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i) instanceof String) {
                entries.set(i, renamed((String) entries.get(i), own, base, name));
            }
        }
    }

    private static String renamed(String type, String own, String base, String name) {
        return type.equals(own) || type.equals(base) ? name : type;
    }
}
