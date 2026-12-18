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
 * <p><b>Lighting.</b> A custom item renderer is lit by the GUI's two lights, which multiply the three visible sides'
 * colour by {@code 1.32} (top), {@code 0.637} (south, left) and {@code 0.435} (east, right), where a vanilla cube is
 * drawn at {@code 1.0, 0.8, 0.6}. The core draws every box with the vanilla factors, so this class tints each side by
 * the ratio of the two, clamping each channel at 255 like OpenGL does (see {@link #shade}).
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

    /**
     * What the GUI's lighting multiplies a visible side's colour with: the ambient 0.4 plus the two diffuse lights of 0.6
     * on that side's normal. The top comes out at 1.32, and OpenGL clamps the lit colour of a vertex per channel, so a
     * top whose colour is below 0.757 is made brighter and a white one stays white. Measured on the captured facades,
     * whose south side is 0.796 of what the core draws.
     */
    static final double LIGHT_TOP = 1.32;
    static final double LIGHT_SOUTH = 0.6365755;
    static final double LIGHT_EAST = 0.4347021;
    /** What the core's box renderer multiplies each visible side with (vanilla's world factors). */
    static final double CORE_TOP = 1.0;
    static final double CORE_SOUTH = 0.8;
    static final double CORE_EAST = 0.6;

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

    /**
     * The layers with the facade's own lighting on top of the one the core applies: the tint of each layer is
     * multiplied by {@code light / core} and each channel is clamped at 255, which is what OpenGL does with a lit
     * colour (the colour is {@code texture * min(1, tint * light)}). A side the game lights more than the core does
     * (the top, at 1.32) is therefore made brighter unless the tint is already near white, and an untinted layer (white)
     * stays as it is. A tile of a texture sheet cannot be tinted and is left alone.
     */
    static List<Layer> shade(List<Layer> layers, double light, double core) {
        double factor = light / core;
        if (Math.abs(factor - 1.0) < 0.0001) {
            return layers;
        }
        List<Layer> out = new ArrayList<Layer>(layers.size());
        for (Layer layer : layers) {
            if (layer.columns() != 1 || layer.rows() != 1) {
                out.add(layer);
                continue;
            }
            int tint = layer.tint();
            int r = tint < 0 ? 255 : tint >> 16 & 0xFF;
            int g = tint < 0 ? 255 : tint >> 8 & 0xFF;
            int b = tint < 0 ? 255 : tint & 0xFF;
            int shaded = scale(r, factor) << 16 | scale(g, factor) << 8 | scale(b, factor);
            if (tint < 0 && shaded == 0xFFFFFF) {
                out.add(layer); // white lit up is clamped back to white: nothing changes
            } else {
                out.add(Layer.tinted(shaded, layer.candidates().toArray(new String[0])));
            }
        }
        return out;
    }

    private static int scale(int channel, double factor) {
        return Math.min(255, (int) Math.round(channel * factor));
    }

    /** One box with the host's three visible sides, each lit like the game lights it. */
    private static Box visible(Box box, Host host, Face... faces) {
        for (Face face : faces) {
            switch (face) {
                case UP:
                    box = box.face(face, shade(host.top(), LIGHT_TOP, CORE_TOP));
                    break;
                case SOUTH:
                    box = box.face(face, shade(host.south(), LIGHT_SOUTH, CORE_SOUTH));
                    break;
                case EAST:
                    box = box.face(face, shade(host.east(), LIGHT_EAST, CORE_EAST));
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
            double light = face == Face.UP ? LIGHT_TOP : face == Face.SOUTH ? LIGHT_SOUTH : LIGHT_EAST;
            double core = face == Face.UP ? CORE_TOP : face == Face.SOUTH ? CORE_SOUTH : CORE_EAST;
            box = box.face(face, shade(Collections.singletonList(Layer.of(PIPE_TEXTURE)), light, core));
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
