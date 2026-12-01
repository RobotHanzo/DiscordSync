package dev.robothanzo.discordsync.forge.v1_7_10.item.tooltip;

import dev.robothanzo.discordsync.core.platform.PlatformLogger;
import dev.robothanzo.discordsync.forge.v1_7_10.item.ghost.Ghost;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The lines a mod adds to its items' tooltips (its {@code addInformation}), on a server where the game has removed
 * that method from most of them.
 *
 * <p>Two ways to get them. When the mod left the method callable it is called directly. When it marked the method
 * client-only (most mods do), FML deleted it from the loaded class, and {@link Ghost} rebuilds the item's classes
 * from the mod's jar to call it. A tooltip that really needs the client (a key being held, the GUI) stops with an
 * error part way: what it had added by then is kept, and the failure is mentioned once in the log.
 */
public final class ModTooltips {

    private static final String[] NAMES = {"addInformation", "func_77624_a"};
    private static final MethodType TYPE =
        MethodType.methodType(void.class, ItemStack.class, EntityPlayer.class, List.class, boolean.class);

    /** One way of asking an item for its lines. */
    private interface Source {
        void addTo(Item item, ItemStack stack, EntityPlayer player, List<Object> lines) throws Throwable;
    }

    private static final Map<Class<?>, Optional<Source>> DIRECT = new ConcurrentHashMap<Class<?>, Optional<Source>>();
    private static final Map<Class<?>, Optional<Source>> RECOVERED = new ConcurrentHashMap<Class<?>, Optional<Source>>();
    private static final Set<Class<?>> REPORTED = ConcurrentHashMap.newKeySet();
    /** Why a rebuilt copy of an item's classes could not be made, for the log. */
    private static final Map<Class<?>, String> COPY_FAILED = new ConcurrentHashMap<Class<?>, String>();

    private ModTooltips() {
    }

    /**
     * @param recover whether to rebuild methods the game removed (see {@link Ghost}), or only call what is there
     */
    static List<String> lines(Item item, ItemStack stack, EntityPlayer player, boolean recover, PlatformLogger logger) {
        List<Object> lines = new ArrayList<Object>();
        Class<?> type = item.getClass();
        Map<Class<?>, Optional<Source>> cache = recover ? RECOVERED : DIRECT;
        Optional<Source> source = cache.get(type);
        if (source == null) {
            source = create(type, recover, logger);
            cache.put(type, source);
        }
        if (source.isPresent()) {
            try {
                source.get().addTo(item, stack, player, lines);
            } catch (LinkageError e) {
                // The real method links to something a server has lost (the game's own empty addInformation, say).
                // The rebuilt copy has those calls taken out, so it gets a go before the lines are given up.
                lines.clear();
                Optional<Source> ghost = recover ? ghostSource(type) : Optional.<Source>empty();
                if (ghost.isPresent() && ghost.get() != source.get()) {
                    cache.put(type, ghost);
                    try {
                        ghost.get().addTo(item, stack, player, lines);
                    } catch (Throwable again) {
                        report(type, "its tooltip needs something a server does not have", again, logger);
                    }
                } else {
                    report(type, "its tooltip needs something a server does not have", e, logger);
                }
            } catch (Exception | StackOverflowError e) {
                report(type, "its tooltip needs something a server does not have", e, logger);
            } catch (Throwable e) {
                report(type, "its tooltip failed", e, logger);
            }
        }
        List<String> out = new ArrayList<String>(lines.size());
        for (Object line : lines) {
            out.add(String.valueOf(line));
        }
        return out;
    }

    private static void report(Class<?> type, String why, Throwable error, PlatformLogger logger) {
        String copy = COPY_FAILED.get(type);
        String message = "Some extra tooltip lines of " + type.getName() + " could not be read (" + why + ": " + error
            + (copy == null ? "" : "; the rebuilt copy could not be made either: " + copy) + ")";
        if (REPORTED.add(type)) {
            logger.info(message + ". This is mentioned once; set items.mod-tooltips to false to stop trying.");
        } else {
            logger.debug(message);
        }
    }

    /** A source that runs the item's tooltip method on a rebuilt copy of its classes, when that can be made. */
    private static Optional<Source> ghostSource(Class<?> type) {
        try {
            final Ghost ghost = Ghost.of(type);
            final MethodHandle method = ghost == null ? null : ghost.method(TYPE, Ghost.TOOLTIP_NAMES);
            if (method == null) {
                return Optional.empty();
            }
            return Optional.<Source>of(new Source() {
                @Override
                public void addTo(Item item, ItemStack stack, EntityPlayer player, List<Object> lines) throws Throwable {
                    method.invokeWithArguments(ghost.instance(item), stack, player, lines, Boolean.FALSE);
                }
            });
        } catch (Throwable e) {
            COPY_FAILED.put(type, String.valueOf(e));
            return Optional.empty();
        }
    }

    private static Optional<Source> create(Class<?> type, boolean recover, PlatformLogger logger) {
        try {
            if (recover) {
                final Ghost ghost = Ghost.of(type);
                final MethodHandle method = ghost == null || !ghost.removedTooltip() ? null
                    : ghost.method(TYPE, Ghost.TOOLTIP_NAMES);
                if (method != null) {
                    return Optional.<Source>of(new Source() {
                        @Override
                        public void addTo(Item item, ItemStack stack, EntityPlayer player, List<Object> lines)
                            throws Throwable {
                            method.invokeWithArguments(ghost.instance(item), stack, player, lines, Boolean.FALSE);
                        }
                    });
                }
            }
        } catch (Throwable e) {
            report(type, "its classes could not be rebuilt", e, logger);
            return Optional.empty();
        }
        return direct(type);
    }

    /** The method the mod left in its class, found without looking at the rest of the class (see below). */
    private static Optional<Source> direct(Class<?> type) {
        MethodHandles.Lookup lookup = MethodHandles.lookup();
        for (String name : NAMES) {
            try {
                // findVirtual resolves just this method. getDeclaredMethod would load every type in every method
                // signature of the class, and fail on a mod's unmarked client-only method.
                final MethodHandle handle = lookup.findVirtual(type, name, TYPE);
                if (lookup.revealDirect(handle).getDeclaringClass().getName().startsWith("net.minecraft.")) {
                    continue; // the game's own is empty
                }
                return Optional.<Source>of(new Source() {
                    @Override
                    public void addTo(Item item, ItemStack stack, EntityPlayer player, List<Object> lines)
                        throws Throwable {
                        handle.invokeWithArguments(item, stack, player, lines, Boolean.FALSE);
                    }
                });
            } catch (NoSuchMethodException | IllegalAccessException | LinkageError | RuntimeException e) {
                // try the other name
            }
        }
        return Optional.empty();
    }
}
