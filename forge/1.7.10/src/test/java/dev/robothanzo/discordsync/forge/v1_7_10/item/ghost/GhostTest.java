package dev.robothanzo.discordsync.forge.v1_7_10.item.ghost;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import net.minecraft.world.ColorizerGrass;
import org.junit.jupiter.api.Test;
import org.lwjgl.input.Keyboard;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The parts of a mod FML removes from a server are rebuilt from the class file. A unit test has no FML to remove
 * anything, so these classes carry the same marker real mods put on such methods ({@code @SideOnly(CLIENT)}) and the
 * copy is judged by what it does.
 */
class GhostTest {

    private static final MethodType TOOLTIP =
        MethodType.methodType(void.class, ItemStack.class, EntityPlayer.class, List.class, boolean.class);

    @SuppressWarnings({"rawtypes", "unchecked"})
    public static class Parent {
        protected final String prefix = "parent";

        @SideOnly(Side.CLIENT)
        public void addInformation(ItemStack stack, EntityPlayer player, List lines, boolean advanced) {
            lines.add(prefix + " line");
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    public static class Child extends Parent {
        /** Set by the static initialiser, which must not run a second time. */
        private static final String[] NAMES = {"alpha", "beta"};
        private static final AtomicInteger CALLS = new AtomicInteger();
        private final int level;

        public Child(int level) {
            this.level = level;
        }

        @Override
        @SideOnly(Side.CLIENT)
        public void addInformation(ItemStack stack, EntityPlayer player, List lines, boolean advanced) {
            super.addInformation(stack, player, lines, advanced);
            lines.add(NAMES[level] + helper());
            CALLS.incrementAndGet();
        }

        private String helper() {
            return "!";
        }

        /** Needs the real client, so it cannot be in the copy. */
        @SideOnly(Side.CLIENT)
        public String needsTheGame() {
            return String.valueOf(Minecraft.getMinecraft());
        }

        /** The icon register is the one client class a copy is given a stand-in for. */
        @SideOnly(Side.CLIENT)
        public void registerIcons(IIconRegister register) {
            register.registerIcon("anything");
        }

        static int calls() {
            return CALLS.get();
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    public static class StillThere {
        public void addInformation(ItemStack stack, EntityPlayer player, List lines, boolean advanced) {
            lines.add("this one was not removed");
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    public static class FailsHalfWay {
        @SideOnly(Side.CLIENT)
        public void addInformation(ItemStack stack, EntityPlayer player, List lines, boolean advanced) {
            lines.add("before");
            throw new IllegalStateException("needs a real client");
        }
    }

    /** Calls the game's own method, which a server does not have either. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static class ChildOfTheGame extends Item {
        @Override
        @SideOnly(Side.CLIENT)
        public void addInformation(ItemStack stack, EntityPlayer player, List lines, boolean advanced) {
            super.addInformation(stack, player, lines, advanced);
            lines.add("after the game's own");
        }
    }

    private static List<Object> tooltip(Ghost ghost, Object item) throws Throwable {
        MethodHandle method = ghost.method(TOOLTIP, Ghost.TOOLTIP_NAMES);
        List<Object> lines = new ArrayList<Object>();
        method.invokeWithArguments(ghost.instance(item), null, null, lines, Boolean.FALSE);
        return lines;
    }

    @Test
    void aRemovedMethodRunsOnACopyWithTheRealFieldsAndStatics() throws Throwable {
        Ghost ghost = Ghost.of(Child.class);

        assertThat(ghost.removedTooltip()).isTrue();
        int before = Child.calls();
        assertThat(tooltip(ghost, new Child(1))).containsExactly("parent line", "beta!");
        assertThat(Child.calls()).as("the copy shares the real class's statics instead of running its initialiser again")
            .isEqualTo(before + 1);
        assertThat(tooltip(ghost, new Child(0))).as("each call sees the fields of the item it is given")
            .containsExactly("parent line", "alpha!");
    }

    @Test
    void theCopyHasNothingThatNeedsAClientButKeepsTheIconRegister() throws Throwable {
        Ghost ghost = Ghost.of(Child.class);

        List<String> methods = new ArrayList<String>();
        for (java.lang.reflect.Method method : ghost.top().getDeclaredMethods()) {
            methods.add(method.getName());
        }
        assertThat(methods).contains("addInformation", "helper", "registerIcons").doesNotContain("needsTheGame");
        assertThat(ghost.top()).as("a different class from the real one").isNotSameAs(Child.class);
        assertThat(ghost.top().getName()).isEqualTo(Child.class.getName());
    }

    @Test
    void aMethodThatWasNotRemovedNeedsNoRebuild() throws Throwable {
        assertThat(Ghost.of(StillThere.class).removedTooltip()).isFalse();
    }

    @Test
    void aTooltipThatFailsHalfWayHasAlreadyAddedItsEarlierLines() throws Throwable {
        Ghost ghost = Ghost.of(FailsHalfWay.class);
        MethodHandle method = ghost.method(TOOLTIP, Ghost.TOOLTIP_NAMES);
        List<Object> lines = new ArrayList<Object>();
        Object copy = ghost.instance(new FailsHalfWay());

        assertThatThrownBy(() -> method.invokeWithArguments(copy, null, null, lines, Boolean.FALSE))
            .isInstanceOf(IllegalStateException.class).hasMessage("needs a real client");

        assertThat(lines).containsExactly("before");
    }

    @Test
    void aCallToTheGamesOwnRemovedMethodIsSkipped() throws Throwable {
        Ghost ghost = Ghost.of(ChildOfTheGame.class);

        assertThat(tooltip(ghost, new ChildOfTheGame())).containsExactly("after the game's own");
    }

    @Test
    void aClassTheGameOwnsIsNeverCopied() throws Throwable {
        assertThat(Ghost.of(Item.class)).isNull();
        assertThat(Ghost.of(Object.class)).isNull();
    }

    /** Asks whether shift or a key is held: a server has no keyboard, so the answer is no. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static class Shifty {
        @SideOnly(Side.CLIENT)
        public void addInformation(ItemStack stack, EntityPlayer player, List lines, boolean advanced) {
            lines.add(GuiScreen.isShiftKeyDown() ? "detail" : "compact");
            lines.add(Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) ? "key" : "no key");
        }
    }

    /** Keeps a value of one of its own inner types, which the copy has its own version of. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static class WithKind extends Item {
        public enum Kind { A, B }

        private final Kind kind = Kind.B;

        @Override
        @SideOnly(Side.CLIENT)
        public void addInformation(ItemStack stack, EntityPlayer player, List lines, boolean advanced) {
            lines.add(kind.name());
        }
    }

    public static class Plain extends Item {
    }

    /** {@code super.addInformation} names {@code Plain}, which does not declare it: the game's own gets it. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static class Fancy extends Plain {
        @Override
        @SideOnly(Side.CLIENT)
        public void addInformation(ItemStack stack, EntityPlayer player, List lines, boolean advanced) {
            super.addInformation(stack, player, lines, advanced);
            lines.add("fancy");
        }
    }

    @Test
    void shiftAndKeysAreNotHeldOnAServer() throws Throwable {
        assertThat(tooltip(Ghost.of(Shifty.class), new Shifty())).containsExactly("compact", "no key");
    }

    @Test
    void aValueOfAnInnerTypeBecomesTheCopysOwnValue() throws Throwable {
        assertThat(tooltip(Ghost.of(WithKind.class), new WithKind())).containsExactly("B");
    }

    @Test
    void aSuperCallThroughAModClassIntoTheGameIsSkipped() throws Throwable {
        assertThat(tooltip(Ghost.of(Fancy.class), new Fancy())).containsExactly("fancy");
    }

    // ------------------------------------------------------------------ icons

    /**
     * Registers one texture per sub-type, as a great many mods do. (Not an {@code Item}: where the game's own
     * {@code registerIcons} still exists, as in a unit test, the loader would have to agree with it on the register's
     * type. On a server it is gone.)
     */
    public static class Gems {
        private IIcon[] icons;

        @SideOnly(Side.CLIENT)
        public void registerIcons(IIconRegister register) {
            icons = new IIcon[3];
            for (int i = 0; i < icons.length; i++) {
                icons[i] = register.registerIcon("gemmod:gem" + i);
            }
        }

        @SideOnly(Side.CLIENT)
        public IIcon getIconFromDamage(int damage) {
            return icons[damage % icons.length];
        }
    }

    /** Keeps its icon in the game's own {@code itemIcon} field, which a server does not have. */
    public static class Gem extends Item {
        @SideOnly(Side.CLIENT)
        public void setUp(IIconRegister register) {
            itemIcon = register.registerIcon("gemmod:single");
        }

        @Override
        @SideOnly(Side.CLIENT)
        public IIcon getIconFromDamage(int damage) {
            return itemIcon;
        }
    }

    private static Object registered(Ghost ghost, Object real, String registerMethod, IconRegister.Atlas atlas)
        throws Throwable {
        Object copy = ghost.instance(real);
        Object register = IconRegister.create(ghost, atlas);
        ghost.method(MethodType.methodType(void.class, ghost.registerType()), registerMethod)
            .invokeWithArguments(copy, register);
        return copy;
    }

    @Test
    void anItemsOwnRegisterIconsIsReplayedAndTellsWhichNameEachSubTypeHas() throws Throwable {
        Ghost ghost = Ghost.of(Gems.class);
        Object copy = registered(ghost, new Gems(), "registerIcons", IconRegister.Atlas.ITEMS);

        MethodHandle byDamage = ghost.method(MethodType.methodType(IIcon.class, int.class), "getIconFromDamage");
        IconRegister.Named second = (IconRegister.Named) byDamage.invokeWithArguments(copy, 1);

        assertThat(second.iconName()).isEqualTo("gemmod:gem1");
        assertThat(second.atlas()).isEqualTo(IconRegister.Atlas.ITEMS);
        assertThat(((IconRegister.Named) byDamage.invokeWithArguments(copy, 5)).iconName()).isEqualTo("gemmod:gem2");
    }

    @Test
    void theGamesOwnItemIconFieldIsKeptInASideTable() throws Throwable {
        Ghost ghost = Ghost.of(Gem.class);
        Object copy = registered(ghost, new Gem(), "setUp", IconRegister.Atlas.BLOCKS);

        MethodHandle byDamage = ghost.method(MethodType.methodType(IIcon.class, int.class), "getIconFromDamage");

        assertThat(((IconRegister.Named) byDamage.invokeWithArguments(copy, 0)).iconName()).isEqualTo("gemmod:single");
        assertThat(((IconRegister.Named) IconSlots.getItem(copy)).atlas()).isEqualTo(IconRegister.Atlas.BLOCKS);
    }

    // ------------------------------------------------------------------ what a server has lost

    /** Takes the grass colour from the client's biome map, which a server does not have. */
    public static class Grassy extends Item {
        @Override
        @SideOnly(Side.CLIENT)
        public int getColorFromItemStack(ItemStack stack, int pass) {
            return ColorizerGrass.getGrassColor(0.5D, 1.0D);
        }
    }

    /** Asks itself for a picture it inherits from the game: the stored one is what the game would hand back. */
    public static class Inherits extends Item {
        @SideOnly(Side.CLIENT)
        public void setUp(IIconRegister register) {
            itemIcon = register.registerIcon("gemmod:inherited");
        }

        @SideOnly(Side.CLIENT)
        public IIcon pick(int damage) {
            return getIconFromDamage(damage);
        }
    }

    @Test
    void theGrassColourIsAFixedOneOnAServer() throws Throwable {
        Ghost ghost = Ghost.of(Grassy.class);
        MethodHandle color = ghost.method(MethodType.methodType(int.class, ItemStack.class, int.class),
            "getColorFromItemStack");

        assertThat(color.invokeWithArguments(ghost.instance(new Grassy()), null, 0)).isEqualTo(0x7CBD6B);
    }

    @Test
    void aCallToAMethodTheClassOnlyInheritsReadsTheStoredIcon() throws Throwable {
        Ghost ghost = Ghost.of(Inherits.class);
        Object copy = registered(ghost, new Inherits(), "setUp", IconRegister.Atlas.ITEMS);

        MethodHandle pick = ghost.method(MethodType.methodType(IIcon.class, int.class), "pick");

        assertThat(((IconRegister.Named) pick.invokeWithArguments(copy, 0)).iconName()).isEqualTo("gemmod:inherited");
    }
}
