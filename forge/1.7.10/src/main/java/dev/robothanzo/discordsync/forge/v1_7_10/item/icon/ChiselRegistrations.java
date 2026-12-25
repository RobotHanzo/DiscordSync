package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Finds out which texture each Chisel variation has from the code that registers them, because a server keeps none: the
 * name given to {@code CarvableHelper.addVariation} is only stored on a client. This follows each registration method far
 * enough to see the constants it passes on, without running any of it: what is not a constant stays unknown, and a
 * condition on something unknown (a config switch, a loaded mod) does not branch.
 */
final class ChiselRegistrations {

    private static final String HELPER = "com/cricketcraft/chisel/api/carving/CarvableHelper";
    private static final String GAME_REGISTRY = "cpw/mods/fml/common/registry/GameRegistry";
    private static final String BLOCKS = "net/minecraft/init/Blocks";
    private static final String BUILDER = "java/lang/StringBuilder";
    private static final String BLOCK_PACKAGE = "team/chisel/block/";
    /** No registration method is this long; a loop that cannot end because its bound is unknown stops here. */
    private static final int STEPS = 100000;

    private static final Object UNKNOWN = new Object();

    /** What one metadata of a block looks like: a texture of a mod, or another block. */
    static final class Variation {
        final String domain;
        /** Below {@code textures/blocks/}, without the suffix of the texture type; {@code null} for a block's look. */
        final String texture;
        /** The block whose look it takes, or {@code null}. */
        final Object block;
        final int blockMeta;
        /** A second texture, below {@code textures/blocks/}, that shows through this one, or {@code null}. */
        final String under;
        /** Whether what is under it is painted the colour of the block's metadata. */
        final boolean glows;
        /** Whether only the top left quarter of the texture is shown. */
        final boolean quarter;

        Variation(String domain, String texture, Object block, int blockMeta, String under, boolean glows,
                  boolean quarter) {
            this.quarter = quarter;
            this.domain = domain;
            this.texture = texture;
            this.block = block;
            this.blockMeta = blockMeta;
            this.under = under;
            this.glows = glows;
        }

        @Override
        public String toString() {
            return texture != null ? domain + ":" + texture : "block " + block + "@" + blockMeta;
        }
    }

    /**
     * Something the code made with {@code new}: a block once it has been registered under a name, or a manager of the
     * textures of one variation.
     */
    private static final class Made {
        final String type;
        final Map<Integer, Variation> variations = new TreeMap<Integer, Variation>();
        Object[] args = new Object[0];
        String under;
        boolean glows;

        Made(String type) {
            this.type = type;
        }
    }

    private static final class Helper {
        final Made block;

        Helper(Made block) {
            this.block = block;
        }
    }

    private static final class Text {
        final StringBuilder value = new StringBuilder();
        boolean unknown;
    }

    private final ClassLoader loader;
    /** What the code has stored in static fields, and a stand-in for each static array it fills. */
    private final Map<String, Object> statics = new HashMap<String, Object>();
    private final Map<String, Map<Integer, Variation>> found = new HashMap<String, Map<Integer, Variation>>();

    private ChiselRegistrations(ClassLoader loader) {
        this.loader = loader;
    }

    /**
     * The variations registered by the given classes' {@code addBlocks} methods, by the name each block was registered
     * under (without the mod's prefix) and then by metadata.
     *
     * @param loader where static values the code reads are looked up
     */
    static Map<String, Map<Integer, Variation>> read(List<byte[]> classes, ClassLoader loader) {
        ChiselRegistrations reader = new ChiselRegistrations(loader);
        for (byte[] bytes : classes) {
            try {
                ClassNode node = new ClassNode();
                new ClassReader(bytes).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                for (MethodNode method : node.methods) {
                    if (method.name.equals("addBlocks") && method.desc.equals("()V")) {
                        reader.follow(method);
                    }
                }
            } catch (RuntimeException | LinkageError e) {
                // a method this cannot follow: its blocks keep whatever they had without it
            }
        }
        return reader.found;
    }

    private void follow(MethodNode method) {
        List<Object> stack = new ArrayList<Object>();
        Map<Integer, Object> locals = new HashMap<Integer, Object>();
        AbstractInsnNode insn = method.instructions.getFirst();
        for (int step = 0; insn != null && step < STEPS; step++) {
            AbstractInsnNode next = insn.getNext();
            int opcode = insn.getOpcode();
            switch (opcode) {
                case -1: // a label or line number
                case Opcodes.NOP:
                case Opcodes.CHECKCAST:
                    break;
                case Opcodes.ACONST_NULL:
                    stack.add(null);
                    break;
                case Opcodes.ICONST_M1:
                case Opcodes.ICONST_0:
                case Opcodes.ICONST_1:
                case Opcodes.ICONST_2:
                case Opcodes.ICONST_3:
                case Opcodes.ICONST_4:
                case Opcodes.ICONST_5:
                    stack.add(opcode - Opcodes.ICONST_0);
                    break;
                case Opcodes.FCONST_0:
                case Opcodes.FCONST_1:
                case Opcodes.FCONST_2:
                    stack.add(UNKNOWN);
                    break;
                case Opcodes.BIPUSH:
                case Opcodes.SIPUSH:
                    stack.add(((IntInsnNode) insn).operand);
                    break;
                case Opcodes.LDC: {
                    Object constant = ((LdcInsnNode) insn).cst;
                    stack.add(constant instanceof String || constant instanceof Integer ? constant : UNKNOWN);
                    break;
                }
                case Opcodes.ILOAD:
                case Opcodes.FLOAD:
                case Opcodes.ALOAD: {
                    int local = ((VarInsnNode) insn).var;
                    stack.add(locals.containsKey(local) ? locals.get(local) : UNKNOWN);
                    break;
                }
                case Opcodes.ISTORE:
                case Opcodes.FSTORE:
                case Opcodes.ASTORE:
                    locals.put(((VarInsnNode) insn).var, pop(stack));
                    break;
                case Opcodes.IINC: {
                    IincInsnNode add = (IincInsnNode) insn;
                    Object value = locals.get(add.var);
                    locals.put(add.var, value instanceof Integer ? (Integer) value + add.incr : UNKNOWN);
                    break;
                }
                case Opcodes.DUP:
                    stack.add(stack.get(stack.size() - 1));
                    break;
                case Opcodes.POP:
                    pop(stack);
                    break;
                case Opcodes.IADD:
                case Opcodes.ISUB:
                case Opcodes.IMUL:
                case Opcodes.IDIV:
                case Opcodes.IREM:
                case Opcodes.ISHL:
                case Opcodes.ISHR:
                case Opcodes.IAND:
                case Opcodes.IOR: {
                    Object right = pop(stack);
                    stack.add(arithmetic(opcode, pop(stack), right));
                    break;
                }
                case Opcodes.NEWARRAY:
                case Opcodes.ANEWARRAY: {
                    Object length = pop(stack);
                    stack.add(length instanceof Integer && (Integer) length >= 0 && (Integer) length < 4096
                        ? new Object[(Integer) length] : UNKNOWN);
                    break;
                }
                case Opcodes.ARRAYLENGTH: {
                    Object array = pop(stack);
                    stack.add(array instanceof Object[] ? (Object) ((Object[]) array).length : UNKNOWN);
                    break;
                }
                case Opcodes.IALOAD:
                case Opcodes.AALOAD: {
                    Object index = pop(stack);
                    Object array = pop(stack);
                    stack.add(array instanceof Object[] && index instanceof Integer
                        ? ((Object[]) array)[(Integer) index] : UNKNOWN);
                    break;
                }
                case Opcodes.IASTORE:
                case Opcodes.AASTORE: {
                    Object value = pop(stack);
                    Object index = pop(stack);
                    Object array = pop(stack);
                    if (array instanceof Object[] && index instanceof Integer) {
                        ((Object[]) array)[(Integer) index] = value;
                    }
                    break;
                }
                case Opcodes.NEW:
                    stack.add(((TypeInsnNode) insn).desc.equals(BUILDER) ? new Text()
                        : new Made(((TypeInsnNode) insn).desc));
                    break;
                case Opcodes.GETSTATIC:
                    stack.add(staticField((FieldInsnNode) insn));
                    break;
                case Opcodes.GETFIELD: {
                    Object owner = pop(stack);
                    stack.add(owner instanceof Made && ((FieldInsnNode) insn).name.equals("carverHelper")
                        ? new Helper((Made) owner) : UNKNOWN);
                    break;
                }
                case Opcodes.PUTFIELD:
                    pop(stack);
                    pop(stack);
                    break;
                case Opcodes.PUTSTATIC: {
                    FieldInsnNode field = (FieldInsnNode) insn;
                    statics.put(field.owner + '.' + field.name, pop(stack));
                    break;
                }
                case Opcodes.INVOKEVIRTUAL:
                case Opcodes.INVOKESPECIAL:
                case Opcodes.INVOKEINTERFACE:
                case Opcodes.INVOKESTATIC:
                    invoke((MethodInsnNode) insn, stack);
                    break;
                case Opcodes.GOTO:
                    next = ((JumpInsnNode) insn).label;
                    break;
                case Opcodes.IFEQ:
                case Opcodes.IFNE:
                case Opcodes.IFLT:
                case Opcodes.IFGE:
                case Opcodes.IFGT:
                case Opcodes.IFLE: {
                    Object value = pop(stack);
                    if (value instanceof Integer && jumps(opcode - Opcodes.IFEQ, (Integer) value, 0)) {
                        next = ((JumpInsnNode) insn).label;
                    }
                    break;
                }
                case Opcodes.IF_ICMPEQ:
                case Opcodes.IF_ICMPNE:
                case Opcodes.IF_ICMPLT:
                case Opcodes.IF_ICMPGE:
                case Opcodes.IF_ICMPGT:
                case Opcodes.IF_ICMPLE: {
                    Object right = pop(stack);
                    Object left = pop(stack);
                    if (left instanceof Integer && right instanceof Integer
                        && jumps(opcode - Opcodes.IF_ICMPEQ, (Integer) left, (Integer) right)) {
                        next = ((JumpInsnNode) insn).label;
                    }
                    break;
                }
                case Opcodes.IFNULL:
                case Opcodes.IFNONNULL:
                    pop(stack);
                    break;
                default:
                    return; // returns, throws, switches: nothing more to see
            }
            insn = next;
        }
    }

    private static boolean jumps(int comparison, int left, int right) {
        switch (comparison) {
            case 0:
                return left == right;
            case 1:
                return left != right;
            case 2:
                return left < right;
            case 3:
                return left >= right;
            case 4:
                return left > right;
            default:
                return left <= right;
        }
    }

    private static Object arithmetic(int opcode, Object left, Object right) {
        if (!(left instanceof Integer) || !(right instanceof Integer)) {
            return UNKNOWN;
        }
        int a = (Integer) left;
        int b = (Integer) right;
        switch (opcode) {
            case Opcodes.IADD:
                return a + b;
            case Opcodes.ISUB:
                return a - b;
            case Opcodes.IMUL:
                return a * b;
            case Opcodes.IDIV:
                return b == 0 ? UNKNOWN : (Object) (a / b);
            case Opcodes.IREM:
                return b == 0 ? UNKNOWN : (Object) (a % b);
            case Opcodes.ISHL:
                return a << b;
            case Opcodes.ISHR:
                return a >> b;
            case Opcodes.IAND:
                return a & b;
            default:
                return a | b;
        }
    }

    private static Object pop(List<Object> stack) {
        return stack.remove(stack.size() - 1);
    }

    /**
     * The constants the code reads: vanilla's blocks, lists of names (the dye colours), enum values and the
     * configuration's switches (which pick the pillar textures). What it keeps in a static array itself (the blocks of
     * each wood) is followed in a stand-in; anything else is unknown.
     */
    private Object staticField(FieldInsnNode field) {
        String name = field.owner + '.' + field.name;
        if (statics.containsKey(name)) {
            return statics.get(name);
        }
        if (field.owner.equals(BLOCKS)) {
            return value(field);
        }
        if (field.desc.equals("Z")) {
            Object set = value(field);
            return set instanceof Boolean ? (Object) ((Boolean) set ? 1 : 0) : UNKNOWN;
        }
        if (field.desc.equals("[Ljava/lang/String;")) {
            Object names = value(field);
            return names instanceof String[] ? ((String[]) names).clone() : UNKNOWN;
        }
        if (field.desc.equals("L" + field.owner + ";")) {
            Object constant = value(field);
            return constant instanceof Enum ? constant : UNKNOWN;
        }
        if (field.desc.charAt(0) != '[') {
            return UNKNOWN;
        }
        Object real = value(field);
        Object[] array = new Object[real instanceof Object[] ? ((Object[]) real).length : 64];
        Arrays.fill(array, UNKNOWN);
        statics.put(name, array);
        return array;
    }

    private Object value(FieldInsnNode field) {
        try {
            Field declared = Class.forName(field.owner.replace('/', '.'), true, loader).getDeclaredField(field.name);
            declared.setAccessible(true);
            return declared.get(null);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return UNKNOWN;
        }
    }

    private void invoke(MethodInsnNode call, List<Object> stack) {
        Type[] types = Type.getArgumentTypes(call.desc);
        Object[] args = new Object[types.length];
        for (int i = types.length - 1; i >= 0; i--) {
            args[i] = pop(stack);
        }
        boolean isStatic = call.getOpcode() == Opcodes.INVOKESTATIC;
        Object receiver = isStatic ? null : pop(stack);
        if (receiver instanceof Made && call.name.equals("<init>")) {
            ((Made) receiver).args = args;
            layered((Made) receiver, args);
        }
        Type returns = Type.getReturnType(call.desc);
        Object result = UNKNOWN;
        if (receiver instanceof Text) {
            result = text((Text) receiver, call.name, types, args);
        } else if (receiver instanceof String) {
            result = string((String) receiver, call.name, args);
        } else if (receiver instanceof Helper) {
            helper((Helper) receiver, call.name, types, args);
        } else if (receiver instanceof Made && call.name.equals("create")
            && call.owner.endsWith("CarvableStairsMaker")) {
            stairs((Made) receiver, args);
        } else if (receiver instanceof Made && returns.getSort() == Type.OBJECT) {
            result = receiver; // the setters of a block hand the block back
        } else if (isStatic && call.owner.equals(GAME_REGISTRY) && call.name.equals("registerBlock")) {
            register(args);
            result = args.length > 0 ? args[0] : UNKNOWN;
        } else if (isStatic && call.owner.equals("java/lang/String") && call.name.equals("valueOf")
            && args.length == 1 && args[0] instanceof Integer) {
            result = args[0].toString();
        } else if (isStatic && call.name.startsWith("access$") && args.length == 0) {
            result = accessor(call);
        } else if (call.owner.equals("java/util/Iterator") && call.name.equals("hasNext")) {
            // What a list holds is not known, so a loop over one is left out; followed, it would never end.
            result = 0;
        }
        if (returns.getSort() != Type.VOID) {
            stack.add(result);
        }
    }

    /** Some blocks are made with the texture that is drawn under each of their variations. */
    private static void layered(Made block, Object[] args) {
        if (!block.type.startsWith(BLOCK_PACKAGE) || args.length == 0 || !(args[args.length - 1] instanceof String)) {
            return;
        }
        String type = block.type.substring(BLOCK_PACKAGE.length());
        block.glows = type.equals("BlockCarvableGlow");
        if (block.glows || type.equals("BlockCarvableLayered") || type.equals("BlockWaterstone")
            || type.equals("BlockLavastone")) {
            block.under = (String) args[args.length - 1];
        }
    }

    /**
     * Chisel's stairs: the maker is given the variations, then makes a row of blocks named {@code name.0}, {@code name.1}
     * and so on, each with two of them, at metadata 0 and 8.
     */
    private void stairs(Made maker, Object[] args) {
        if (args.length < 2 || !(args[args.length - 2] instanceof String)
            || !(args[args.length - 1] instanceof Object[])) {
            return;
        }
        int blocks = ((Object[]) args[args.length - 1]).length;
        for (int block = 0; block < blocks; block++) {
            Map<Integer, Variation> two = new TreeMap<Integer, Variation>();
            for (int half = 0; half < 2; half++) {
                Variation variation = maker.variations.get(block * 2 + half);
                if (variation != null) {
                    two.put(half * 8, variation);
                }
            }
            if (!two.isEmpty()) {
                found.put(args[args.length - 2] + "." + block, two);
            }
        }
    }

    private static Object text(Text builder, String name, Type[] types, Object[] args) {
        if (name.equals("toString")) {
            return builder.unknown ? UNKNOWN : builder.value.toString();
        }
        if ((name.equals("append") || name.equals("<init>")) && args.length == 1) {
            if (args[0] instanceof Integer && types[0].getSort() == Type.CHAR) {
                builder.value.append((char) ((Integer) args[0]).intValue());
            } else if (args[0] instanceof String || args[0] instanceof Integer && types[0].getSort() == Type.INT) {
                builder.value.append(args[0]);
            } else if (types[0].getSort() != Type.INT || !name.equals("<init>")) {
                builder.unknown = true;
            }
        }
        return builder;
    }

    private static Object string(String value, String name, Object[] args) {
        try {
            if (name.equals("toLowerCase") && args.length == 0) {
                return value.toLowerCase(java.util.Locale.ROOT);
            }
            if (name.equals("replaceAll") && args[0] instanceof String && args[1] instanceof String) {
                return value.replaceAll((String) args[0], (String) args[1]);
            }
            if (name.equals("replace") && args[0] instanceof Integer && args[1] instanceof Integer) {
                return value.replace((char) ((Integer) args[0]).intValue(), (char) ((Integer) args[1]).intValue());
            }
            if (name.equals("concat") && args[0] instanceof String) {
                return value.concat((String) args[0]);
            }
        } catch (RuntimeException e) {
            return UNKNOWN;
        }
        return UNKNOWN;
    }

    /** A synthetic reader of a private constant of the outer class (a list of colour names, say). */
    private Object accessor(MethodInsnNode call) {
        try {
            Method method = Class.forName(call.owner.replace('/', '.'), true, loader).getDeclaredMethod(call.name);
            if (!method.isSynthetic() || !Modifier.isStatic(method.getModifiers())) {
                return UNKNOWN;
            }
            method.setAccessible(true);
            Object value = method.invoke(null);
            if (value instanceof Object[]) {
                return ((Object[]) value).clone();
            }
            return value instanceof Integer || value instanceof String ? value : UNKNOWN;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return UNKNOWN;
        }
    }

    private void helper(Helper helper, String name, Type[] types, Object[] args) {
        if (name.equals("addVariation")) {
            variation(helper.block, types, args);
        } else if (name.equals("registerAll") || name.equals("registerBlock")) {
            register(args);
        }
    }

    /**
     * Every overload starts with the description and the metadata. After them, a string is the texture unless a block
     * came first, a further string is the mod the texture belongs to, and a number after a block is its metadata.
     */
    private static void variation(Made block, Type[] types, Object[] args) {
        if (args.length < 3 || !(args[1] instanceof Integer)) {
            return;
        }
        String texture = null;
        String domain = null;
        Object look = null;
        boolean hasBlock = false;
        int blockMeta = 0;
        String controller = null;
        for (int i = 2; i < args.length; i++) {
            String type = types[i].getClassName();
            if (type.equals("java.lang.String")) {
                if (texture == null && !hasBlock) {
                    if (!(args[i] instanceof String)) {
                        return;
                    }
                    texture = (String) args[i];
                } else if (args[i] instanceof String) {
                    domain = (String) args[i];
                }
            } else if (type.equals("net.minecraft.block.Block")) {
                hasBlock = true;
                look = args[i] == UNKNOWN ? null : args[i];
            } else if (type.equals("int") && hasBlock && i > 0 && types[i - 1].getClassName()
                .equals("net.minecraft.block.Block") && args[i] instanceof Integer) {
                blockMeta = (Integer) args[i];
            } else if (args[i] instanceof Made && ((Made) args[i]).type.endsWith("SubmapManagerFakeController")) {
                controller = controller((Made) args[i]);
            } else if (texture == null && !hasBlock && args[i] instanceof Made) {
                texture = managed((Made) args[i]);
            }
        }
        if (controller != null) {
            texture = controller; // the manager's picture is shown, whatever name the variation was given
        }
        if (texture != null || look != null) {
            block.variations.put((Integer) args[1], new Variation(domain == null ? "chisel" : domain, texture,
                texture == null ? look : null, blockMeta, block.under, block.glows, controller != null));
        }
    }

    /**
     * The sheet of a "fake controller", of which the inventory shows a quarter: the one it is made with, or the plain
     * controller's when it is made with none.
     */
    private static String controller(Made manager) {
        Object name = manager.args.length > 1 ? manager.args[1] : null;
        return name instanceof String ? (String) name : "futura/WIP/controller";
    }

    /**
     * The picture Chisel's own texture managers show in the inventory, from what they are made with; {@code null} for a
     * manager whose naming is not known.
     */
    private static String managed(Made manager) {
        Object first = manager.args.length > 0 ? manager.args[0] : null;
        if (!(first instanceof String)) {
            return null;
        }
        String type = manager.type.substring(manager.type.lastIndexOf('/') + 1);
        if (type.equals("SubmapManagerAntiblock")) {
            return "antiblock/" + first + "-antiBlock";
        }
        if (type.equals("SubmapManagerCarpetFloor")) {
            return "carpet/" + first;
        }
        if (type.equals("SubmapManagerSpecialMaterial") && manager.args.length > 1 && manager.args[1] instanceof Enum) {
            return ((Enum<?>) manager.args[1]).name().toLowerCase(java.util.Locale.ROOT) + "/" + first;
        }
        if (type.equals("SubmapManagerVoidstone") || type.equals("SubmapManagerLeaves")) {
            return (String) first;
        }
        return null;
    }

    /** A registration call names the block with its (first) string argument. */
    private void register(Object[] args) {
        if (args.length < 2 || !(args[0] instanceof Made)) {
            return;
        }
        for (int i = 1; i < args.length; i++) {
            if (args[i] instanceof String) {
                found.put((String) args[i], ((Made) args[0]).variations);
                return;
            }
        }
    }
}
