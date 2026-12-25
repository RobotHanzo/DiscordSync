package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.core.item.IconSpec.Box;
import dev.robothanzo.discordsync.core.item.IconSpec.Face;
import dev.robothanzo.discordsync.core.item.IconSpec.Layer;
import dev.robothanzo.discordsync.core.item.IconSpec.Transform;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The shape of a BuildCraft facade in an inventory slot, as boxes. It knows nothing about Minecraft: what the host
 * block shows on the three sides an inventory icon can see comes in as texture layers, the shape comes out as an
 * {@link IconSpec} model.
 *
 * <p>This is what BuildCraft's {@code FacadeItemRenderer} does for {@code ItemRenderType.INVENTORY} (the numbers are
 * the ones of {@code CoreConstants}/{@code TransportConstants}):
 * <ul>
 *   <li>the model is scaled by {@code 1.1} and moved by {@code (-0.3, -0.35, -0.7)} before it is drawn, see
 *       {@link #TRANSFORM};</li>
 *   <li>a <b>solid</b> facade is the panel {@code (0, 0, 14/16)..(1, 1, 1)}, each of its faces drawn with the host
 *       block's icon for that side (south, the face on the left of the slot, is the big one);</li>
 *   <li>a <b>hollow</b> facade is the same panel with a hole of {@code 0.5 x 0.5} in the middle. The real code draws
 *       it as quads of its own: the outer faces of the panel, the faces that line the hole (they are drawn at the
 *       hole's edges but across the whole width of the panel, so they continue inside the solid bars), and the front
 *       and back of each of the four bars. {@link #hollow} reproduces exactly those quads with six boxes. (The
 *       renderer sets a {@code flipTexture}-looking flag while it draws the two side bars; the captured pictures
 *       show no mirroring, so it is not reproduced);</li>
 *   <li>a solid facade of a host whose material is opaque also has the <b>stub</b> of a structure pipe behind it:
 *       a box {@code 0.5 x 0.5 x 7/16} drawn in the pipe's texture, moved by a further {@code +0.25} along z, which
 *       is what sticks out to the right of the panel (and a little above it) in every captured facade.</li>
 * </ul>
 *
 * <p><b>Hidden sides.</b> Only the top, the south face (left in the slot) and the east face (right) of a box can face
 * the viewer. The captured pictures of glass hosts show no trace of the other three sides, which a see-through texture
 * would reveal if they were drawn, so they are left out. That also means a host needs only the pictures of the three
 * sides an inventory cube shows.
 *
 * <p><b>Lighting</b> is the core's: it draws every box as the GUI's two lights show it.
 */
final class FacadeModel {

    /** {@code TransportConstants.FACADE_THICKNESS}. */
    static final double THICKNESS = 2.0 / 16.0;
    /** {@code CoreConstants.PIPE_MIN_POS} and {@code PIPE_MAX_POS}: a pipe is the box {@code 0.25..0.75}. */
    static final double PIPE_MIN = 0.25;
    static final double PIPE_MAX = 0.75;
    /** The stub is one sixteenth shorter than a pipe arm is thick, and shifted back by this much. */
    static final double STUB_SHORTER = 1.0 / 16.0;
    static final double STUB_SHIFT = 0.25;

    /** {@code glScalef(1.1)} and {@code glTranslatef(-0.3, -0.35, -0.7)} of the renderer's inventory case. */
    static final Transform TRANSFORM = Transform.of(1.1, -0.3, -0.35, -0.7);

    /**
     * The texture of the stub: {@code PipeIconProvider.TYPE.PipeStructureCobblestone}, registered by BuildCraft as
     * {@code buildcrafttransport:pipes/pipeStructureCobblestone} in the block atlas.
     */
    static final String PIPE_TEXTURE = "buildcrafttransport:blocks/pipes/pipeStructureCobblestone";

    private FacadeModel() {
    }

    /**
     * What the host block shows on the three sides of an inventory icon: the top, the face on the left (south) and the
     * face on the right (east), one list of layers each, the bottom layer first.
     */
    static final class Host {
        private final List<Layer> top;
        private final List<Layer> south;
        private final List<Layer> east;

        private Host(List<Layer> top, List<Layer> south, List<Layer> east) {
            this.top = top;
            this.south = south;
            this.east = east;
        }

        static Host of(List<Layer> top, List<Layer> south, List<Layer> east) {
            return new Host(copy(top), copy(south), copy(east));
        }

        /** A host that shows the same picture on every side (panes, bars, and every block that has one texture). */
        static Host uniform(List<Layer> all) {
            List<Layer> shared = copy(all);
            return new Host(shared, shared, shared);
        }

        List<Layer> top() {
            return top;
        }

        List<Layer> south() {
            return south;
        }

        List<Layer> east() {
            return east;
        }

        private static List<Layer> copy(List<Layer> layers) {
            if (layers == null || layers.isEmpty()) {
                throw new IllegalArgumentException("A host side needs at least one layer");
            }
            return Collections.unmodifiableList(new ArrayList<Layer>(layers));
        }
    }

    /** One box with the host's three visible sides. */
    private static Box visible(Box box, Host host, Face... faces) {
        for (Face face : faces) {
            switch (face) {
                case UP:
                    box = box.face(face, host.top());
                    break;
                case SOUTH:
                    box = box.face(face, host.south());
                    break;
                case EAST:
                    box = box.face(face, host.east());
                    break;
                default:
                    throw new IllegalArgumentException("Not a visible side: " + face);
            }
        }
        return box;
    }

    /**
     * The facade model.
     *
     * @param hollow     whether it is the frame with a hole in it
     * @param opaqueHost whether the host's material is opaque, which is what makes the real renderer add the stub (to a
     *                   solid facade only)
     */
    static IconSpec of(Host host, boolean hollow, boolean opaqueHost) {
        return hollow ? hollow(host) : solid(host, opaqueHost);
    }

    /** The solid panel, with the stub of a structure pipe behind it when {@code stub}. */
    static IconSpec solid(Host host, boolean stub) {
        List<Box> boxes = new ArrayList<Box>();
        if (stub) {
            boxes.add(stub());
        }
        boxes.add(visible(Box.of(0, 0, 1 - THICKNESS, 1, 1, 1), host, Face.UP, Face.SOUTH, Face.EAST));
        return IconSpec.model(boxes, TRANSFORM);
    }

    /** The structure pipe's stub: bounds {@code 0.25..0.75} in x and y and {@code 0.25..0.6875} in z, moved +0.25 in z. */
    private static Box stub() {
        double zFrom = PIPE_MIN;
        double zTo = PIPE_MAX - STUB_SHORTER;
        Box box = Box.of(PIPE_MIN, PIPE_MIN, zFrom + STUB_SHIFT, PIPE_MAX, PIPE_MAX, zTo + STUB_SHIFT);
        for (Face face : new Face[] {Face.UP, Face.SOUTH, Face.EAST}) {
            box = box.face(face, Collections.singletonList(Layer.of(PIPE_TEXTURE)));
        }
        // RenderBlocks crops each face's texture to the render bounds the renderer set, which are the stub's own
        // bounds before the move along z; only the faces whose texture runs along z are affected by the move.
        return box
            .uv(Face.UP, PIPE_MIN, zFrom, PIPE_MAX, zTo)
            .uv(Face.EAST, zFrom, 1 - PIPE_MAX, zTo, 1 - PIPE_MIN);
    }

    /**
     * The hollow panel. {@code drawHollowCube} draws, with the panel's bounds {@code (0, 0, 14/16)..(1, 1, 1)}:
     * <ul>
     *   <li>the panel's bottom, top, west and east faces over its whole extent (the outside), and again the bottom face
     *       at {@code y = 0.75}, the top face at {@code y = 0.25}, the west face at {@code x = 0.75} and the east face at
     *       {@code x = 0.25} (the walls of the hole, which reach into the bars because they span the whole panel);</li>
     *   <li>the north and south faces of the west bar {@code x 0..0.25} and of the east bar {@code x 0.75..1}, both over
     *       the whole height, and of the bottom and top bars {@code x 0.25..0.75, y 0..0.25 / 0.75..1}.</li>
     * </ul>
     * Of those the view sees the top faces (the outer top and the one at {@code y = 0.25}), the south faces and the east
     * faces (the outer east side and the one at {@code x = 0.25}).
     */
    static IconSpec hollow(Host host) {
        double z0 = 1 - THICKNESS;
        double cavity = (PIPE_MAX - PIPE_MIN) / 2;
        double inner = 1 - cavity;

        // The bottom row's top is the floor of the hole, the top row's top is the outside of the panel.
        Box bottom = visible(Box.of(0, 0, z0, 1, cavity, 1), host, Face.UP);
        Box top = visible(Box.of(0, inner, z0, 1, 1, 1), host, Face.UP);
        // The side columns: their south faces, their east faces (the east side of the panel, the wall of the hole).
        Box west = visible(Box.of(0, 0, z0, cavity, 1, 1), host, Face.SOUTH, Face.EAST);
        Box east = visible(Box.of(inner, 0, z0, 1, 1, 1), host, Face.SOUTH, Face.EAST);
        // The south faces of the bottom and top bars, between the columns.
        Box bottomBar = visible(Box.of(cavity, 0, z0, inner, cavity, 1), host, Face.SOUTH);
        Box topBar = visible(Box.of(cavity, inner, z0, inner, 1, 1), host, Face.SOUTH);
        return IconSpec.model(Arrays.asList(bottom, top, west, east, bottomBar, topBar), TRANSFORM);
    }
}
