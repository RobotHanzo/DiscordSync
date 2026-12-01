package dev.robothanzo.discordsync.forge.v1_7_10.item.tooltip;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The tooltip methods FML removes from a server are rebuilt from the class file. A unit test has no FML to remove
 * anything, so these classes carry the same marker real mods put on such methods ({@code @SideOnly(CLIENT)}) and the
 * copy is judged by what it does.
 */
class GhostItemsTest {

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

        /** Needs a client class, so it cannot be in the copy. */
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
    public static class ChildOfTheGame extends net.minecraft.item.Item {
        @Override
        @SideOnly(Side.CLIENT)
        public void addInformation(ItemStack stack, EntityPlayer player, List lines, boolean advanced) {
            super.addInformation(stack, player, lines, advanced);
            lines.add("after the game's own");
        }
    }

    private static List<Object> run(GhostItems.Plan plan, Object item) throws Throwable {
        List<Object> lines = new ArrayList<Object>();
        plan.addTo(item, null, null, lines);
        return lines;
    }

    @Test
    void aRemovedMethodRunsOnACopyWithTheRealFieldsAndStatics() throws Throwable {
        GhostItems.Plan plan = GhostItems.plan(Child.class);

        assertThat(plan).isNotNull();
        int before = Child.calls();
        assertThat(run(plan, new Child(1))).containsExactly("parent line", "beta!");
        assertThat(Child.calls()).as("the copy shares the real class's statics instead of running its initialiser again")
            .isEqualTo(before + 1);
        assertThat(run(plan, new Child(0))).as("each call sees the fields of the item it is given")
            .containsExactly("parent line", "alpha!");
    }

    @Test
    void theCopyHasNothingThatNeedsAClient() throws Throwable {
        GhostItems.Plan plan = GhostItems.plan(Child.class);

        List<String> methods = new ArrayList<String>();
        for (java.lang.reflect.Method method : plan.ghost().getDeclaredMethods()) {
            methods.add(method.getName());
        }
        assertThat(methods).contains("addInformation", "helper").doesNotContain("registerIcons");
        assertThat(plan.ghost()).as("a different class from the real one").isNotSameAs(Child.class);
        assertThat(plan.ghost().getName()).isEqualTo(Child.class.getName());
    }

    @Test
    void aMethodThatWasNotRemovedNeedsNoCopy() throws Throwable {
        assertThat(GhostItems.plan(StillThere.class)).isNull();
    }

    @Test
    void aTooltipThatFailsHalfWayHasAlreadyAddedItsEarlierLines() throws Throwable {
        GhostItems.Plan plan = GhostItems.plan(FailsHalfWay.class);
        List<Object> lines = new ArrayList<Object>();

        assertThatThrownBy(() -> plan.addTo(new FailsHalfWay(), null, null, lines))
            .isInstanceOf(IllegalStateException.class).hasMessage("needs a real client");

        assertThat(lines).containsExactly("before");
    }

    @Test
    void aCallToTheGamesOwnRemovedMethodIsSkipped() throws Throwable {
        GhostItems.Plan plan = GhostItems.plan(ChildOfTheGame.class);

        assertThat(plan).isNotNull();
        assertThat(run(plan, new ChildOfTheGame())).containsExactly("after the game's own");
    }

    @Test
    void aClassTheGameOwnsIsNeverCopied() throws Throwable {
        assertThat(GhostItems.plan(net.minecraft.item.Item.class)).isNull();
        assertThat(GhostItems.plan(Object.class)).isNull();
    }
}
