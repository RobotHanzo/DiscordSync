package dev.robothanzo.discordsync.core.item;

import dev.robothanzo.discordsync.core.render.BoxModelRenderer;
import dev.robothanzo.discordsync.core.render.Canvas;
import dev.robothanzo.discordsync.core.render.IsometricCube;
import dev.robothanzo.discordsync.core.render.MinecraftFont;
import dev.robothanzo.discordsync.core.render.Texture;
import dev.robothanzo.discordsync.core.render.TextureLibrary;
import dev.robothanzo.discordsync.core.render.TooltipPainter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Draws items the way Minecraft 1.7.10 up to about 1.20 shows them: the inventory icon (a flat sprite, or an
 * isometric cube for blocks) with its stack count and durability bar, and the dark purple-framed hover tooltip.
 */
public final class ClassicItemRenderer implements ItemRenderer {

    /** Icons are 16 pixels wide in the game. */
    private static final int ICON = 16;
    private static final String GLINT = "minecraft:misc/enchanted_item_glint";

    @Override
    public List<RenderedImage> render(ItemSnapshot item, TextureLibrary textures, ItemRenderOptions options)
        throws IOException {
        MinecraftFont font = textures.font();
        Canvas icon = options.icon() ? paintIcon(item, textures, font, options.iconScale()) : null;
        Canvas tooltip = options.tooltip() ? paintTooltip(item, font, options) : null;

        List<RenderedImage> out = new ArrayList<RenderedImage>();
        if (icon != null && tooltip != null && options.combine()) {
            out.add(new RenderedImage("item-tooltip.png", combine(icon, tooltip, options.tooltipScale()).toPng()));
            return out;
        }
        if (icon != null) {
            out.add(new RenderedImage("item.png", icon.toPng()));
        }
        if (tooltip != null) {
            out.add(new RenderedImage("tooltip.png", tooltip.toPng()));
        }
        return out;
    }

    // ------------------------------------------------------------------ tooltip

    /** The color and style mod-name lines are drawn in (blue italic), as NEI, Waila, Jade and REI do. */
    static final String MOD_LINE_STYLE = "§9§o";

    private static Canvas paintTooltip(ItemSnapshot item, MinecraftFont font, ItemRenderOptions options) {
        List<String> lines = new ArrayList<String>(item.tooltip());
        if (lines.isEmpty()) {
            lines.add("§" + item.rarityColor().code() + item.name());
        }
        if (options.showMod() && !item.modName().isEmpty()) {
            lines.add(MOD_LINE_STYLE + item.modName());
        }
        return new TooltipPainter(font).paint(lines, options.tooltipScale());
    }

    /** The icon on the left, vertically centred next to the tooltip. */
    private static Canvas combine(Canvas icon, Canvas tooltip, int tooltipScale) {
        int gap = 4 * tooltipScale;
        Canvas out = new Canvas(icon.width() + gap + tooltip.width(), Math.max(icon.height(), tooltip.height()));
        out.draw(icon, 0, (out.height() - icon.height()) / 2);
        out.draw(tooltip, icon.width() + gap, (out.height() - tooltip.height()) / 2);
        return out;
    }

    // ------------------------------------------------------------------ icon

    /** The inventory slot picture of the item, or {@code null} when no icon could be worked out. */
    private static Canvas paintIcon(ItemSnapshot item, TextureLibrary textures, MinecraftFont font, int scale) {
        IconSpec spec = item.icon();
        if (spec.kind() == IconSpec.Kind.NONE && spec.fallback().isEmpty()) {
            return null;
        }
        // Room for the count, which hangs one pixel past the slot to the right and below.
        int pixels = (item.count() > 1 ? ICON + 2 : ICON) * scale;
        Canvas canvas = new Canvas(pixels, pixels);
        int side = ICON * scale;
        // The client's picture of exactly this stack already has the shimmer of an enchantment in it.
        boolean exact = (spec.fallbackFirst() || textures.capturesFirst())
            && paintSprite(canvas, spec.exactFallback(), textures, side);
        boolean drawn = exact || spec.fallbackFirst() && paintSprite(canvas, spec.fallback(), textures, side);
        boolean layered = false;
        if (!drawn) {
            layered = paintBase(canvas, spec, textures, side);
            drawn = layered;
        }
        if (!drawn) {
            exact = paintSprite(canvas, spec.exactFallback(), textures, side);
            if (!exact && !paintSprite(canvas, spec.fallback(), textures, side)) {
                return null;
            }
        }
        if (item.glint() && !exact) {
            addGlint(canvas, textures, side);
        }
        if (layered && !spec.label().isEmpty()) {
            drawLabel(canvas, font, spec.label(), side);
        }
        if (item.damage() > 0) {
            drawDurability(canvas, item.damage(), scale);
        }
        if (item.count() > 1) {
            drawCount(canvas, font, item.count(), scale);
        }
        return canvas;
    }

    /** A captured inventory sprite of an item, when there is one. */
    private static boolean paintSprite(Canvas canvas, List<IconSpec.Layer> sprite, TextureLibrary textures, int side) {
        Optional<Texture> found = composeFace(sprite, textures);
        if (!found.isPresent()) {
            return false;
        }
        drawSprite(canvas, found.get(), side);
        return true;
    }

    private static boolean paintBase(Canvas canvas, IconSpec spec, TextureLibrary textures, int side) {
        if (spec.kind() == IconSpec.Kind.SPRITE) {
            Optional<Texture> face = composeFace(spec.faces().get(0), textures);
            if (face.isPresent()) {
                drawSprite(canvas, face.get(), side);
                return true;
            }
        } else if (spec.kind() == IconSpec.Kind.CUBE) {
            Optional<Texture> top = composeFace(topLit(spec.faces().get(0)), textures);
            Optional<Texture> left = composeFace(spec.faces().get(1), textures);
            Optional<Texture> right = composeFace(spec.faces().get(2), textures);
            if (top.isPresent() && left.isPresent() && right.isPresent()) {
                Canvas cube = new Canvas(side, side);
                IsometricCube.draw(cube, side, top.get(), left.get(), right.get(), spec.cubeHeight());
                canvas.draw(cube, 0, 0);
                return true;
            }
        } else if (spec.kind() == IconSpec.Kind.MODEL) {
            return paintModel(canvas, spec, textures, side);
        }
        return false;
    }

    /**
     * A model of boxes through the same view as a cube. Like a cube it is dropped, so that a fallback sprite can take its
     * place, rather than drawn with a face missing when a face that names layers has no texture it is built on (see
     * {@link #composeFaceOnBase}: a face whose first layer is missing is missing, whatever overlays it has); nothing is
     * drawn either when the model comes out blank (no boxes, no faces, or entirely outside the slot).
     */
    private static boolean paintModel(Canvas canvas, IconSpec spec, TextureLibrary textures, int side) {
        // A list of layers is composed once for the faces that look up and once for the others, which are lit apart.
        Map<List<IconSpec.Layer>, Optional<Texture>> tops =
            new IdentityHashMap<List<IconSpec.Layer>, Optional<Texture>>();
        Map<List<IconSpec.Layer>, Optional<Texture>> sides =
            new IdentityHashMap<List<IconSpec.Layer>, Optional<Texture>>();
        List<BoxModelRenderer.Part> parts = new ArrayList<BoxModelRenderer.Part>();
        for (IconSpec.Box box : spec.boxes()) {
            BoxModelRenderer.Part part = new BoxModelRenderer.Part(box.x0(), box.y0(), box.z0(), box.x1(), box.y1(),
                box.z1());
            for (IconSpec.Face face : IconSpec.Face.values()) {
                List<IconSpec.Layer> layers = box.layers(face);
                if (layers.isEmpty()) {
                    continue;
                }
                boolean up = face == IconSpec.Face.UP;
                Map<List<IconSpec.Layer>, Optional<Texture>> composed = up ? tops : sides;
                Optional<Texture> texture = composed.get(layers);
                if (texture == null) {
                    texture = composeFaceOnBase(up ? topLit(layers) : layers, textures);
                    composed.put(layers, texture);
                }
                if (!texture.isPresent()) {
                    return false;
                }
                IconSpec.Uv uv = box.uv(face);
                if (uv == null) {
                    part.texture(face.index(), texture.get());
                } else {
                    part.texture(face.index(), texture.get(), uv.u0(), uv.v0(), uv.u1(), uv.v1());
                }
            }
            if (part.hasTexture()) {
                parts.add(part);
            }
        }
        List<BoxModelRenderer.Quad> quads = new ArrayList<BoxModelRenderer.Quad>();
        for (IconSpec.Quad quad : spec.quads()) {
            boolean up = quad.light() == IconSpec.Face.UP;
            Map<List<IconSpec.Layer>, Optional<Texture>> composed = up ? tops : sides;
            Optional<Texture> texture = composed.get(quad.layers());
            if (texture == null) {
                texture = composeFaceOnBase(up ? topLit(quad.layers()) : quad.layers(), textures);
                composed.put(quad.layers(), texture);
            }
            if (!texture.isPresent()) {
                return false;
            }
            int light = quad.light() == null ? BoxModelRenderer.UNLIT : quad.light().index();
            quads.add(new BoxModelRenderer.Quad(texture.get(), light, quad.corner(0), quad.corner(1),
                quad.corner(2), quad.corner(3)));
        }
        if (parts.isEmpty() && quads.isEmpty()) {
            return false;
        }
        IconSpec.Transform transform = spec.transform();
        Canvas model = new Canvas(side, side);
        BoxModelRenderer.draw(model, side, parts, quads, transform.scale(), transform.tx(), transform.ty(),
            transform.tz());
        for (int y = 0; y < side; y++) {
            for (int x = 0; x < side; x++) {
                if (model.pixel(x, y) >>> 24 != 0) {
                    canvas.draw(model, 0, 0);
                    return true;
                }
            }
        }
        return false;
    }

    /** The layers of a face that looks up, with their tints as the inventory lights them. */
    private static List<IconSpec.Layer> topLit(List<IconSpec.Layer> layers) {
        return InventoryRecipes.brightened(layers, IsometricCube.TOP_TINT_LIGHT);
    }

    /**
     * {@link #composeFace} for a face that is built on its first layer (a block's own texture, then overlays such as a
     * tinted grass fringe): empty when none of the first layer's textures is there, even if later layers are, because
     * an overlay without what it overlays is a wrong picture, not a partial one. A later layer that is missing is left
     * out. This is the rule of models and of run time recipes; a cube keeps its older, looser one.
     */
    static Optional<Texture> composeFaceOnBase(List<IconSpec.Layer> layers, TextureLibrary textures) {
        if (layers.isEmpty()) {
            return Optional.empty();
        }
        IconSpec.Layer base = layers.get(0);
        for (String candidate : base.candidates()) {
            if (textures.texture(candidate, base.columns(), base.rows(), base.tile()).isPresent()) {
                return composeFace(layers, textures);
            }
        }
        return Optional.empty();
    }

    /** A texture in greys, stretched as {@link IconSpec.Layer#greyed} describes. */
    private static Texture greyed(Texture texture, double gain) {
        int width = texture.width();
        int[] pixels = new int[width * texture.height()];
        double darkest = 1;
        double brightest = 0;
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = texture.pixel(i % width, i / width);
            if (pixels[i] >>> 24 >= 0x80) {
                double light = luminance(pixels[i]);
                darkest = Math.min(darkest, light);
                brightest = Math.max(brightest, light);
            }
        }
        if (darkest > brightest) {
            return texture;
        }
        brightest = Math.max(brightest, darkest + 0.001);
        double top = Math.min(brightest * gain, 1);
        double bottom = darkest / brightest * top;
        for (int i = 0; i < pixels.length; i++) {
            if (pixels[i] >>> 24 >= 0x80) {
                double share = (luminance(pixels[i]) - darkest) / (brightest - darkest);
                int grey = (int) (Math.max(0.025, Math.min(0.975, bottom + share * (top - bottom))) * 255);
                pixels[i] = 0xFF000000 | grey * 0x010101;
            }
        }
        return new Texture(width, texture.height(), pixels);
    }

    private static double luminance(int argb) {
        return (0.2126 * (argb >> 16 & 0xFF) + 0.7152 * (argb >> 8 & 0xFF) + 0.0722 * (argb & 0xFF)) / 255;
    }

    /** The game does not draw a texel of a slot's item whose alpha is a tenth or less. */
    private static final int ALPHA_TEST = 25;

    /** Stacks the available layers of one face in draw order. */
    static Optional<Texture> composeFace(List<IconSpec.Layer> layers, TextureLibrary textures) {
        Canvas composed = null;
        for (IconSpec.Layer layer : layers) {
            Optional<Texture> found = Optional.empty();
            for (String candidate : layer.candidates()) {
                found = textures.texture(candidate, layer.columns(), layer.rows(), layer.tile());
                if (found.isPresent()) {
                    break;
                }
            }
            if (!found.isPresent()) {
                continue;
            }
            Texture texture = found.get();
            if (layer.greyGain() > 0) {
                texture = greyed(texture, layer.greyGain());
            }
            if (layer.mirroredLeftToRight() || layer.mirroredTopToBottom()) {
                texture = mirrored(texture, layer.mirroredLeftToRight(), layer.mirroredTopToBottom());
            }
            for (int turn = 0; turn < layer.turns(); turn++) {
                texture = InventoryRecipes.turned(texture);
            }
            if (composed == null) {
                composed = new Canvas(texture.width(), texture.height());
            }
            for (int y = 0; y < composed.height(); y++) {
                for (int x = 0; x < composed.width(); x++) {
                    int color = texture.pixel(x * texture.width() / composed.width(),
                        y * texture.height() / composed.height());
                    if (color >>> 24 > ALPHA_TEST) {
                        composed.blend(x, y, layer.tint() < 0 ? color : Canvas.tint(color, layer.tint()));
                    }
                }
            }
        }
        if (composed == null) {
            return Optional.empty();
        }
        int[] pixels = new int[composed.width() * composed.height()];
        for (int y = 0; y < composed.height(); y++) {
            for (int x = 0; x < composed.width(); x++) {
                pixels[y * composed.width() + x] = composed.pixel(x, y);
            }
        }
        return Optional.of(new Texture(composed.width(), composed.height(), pixels));
    }

    private static Texture mirrored(Texture texture, boolean leftToRight, boolean topToBottom) {
        int width = texture.width();
        int height = texture.height();
        int[] pixels = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                pixels[y * width + x] = texture.pixel(leftToRight ? width - 1 - x : x,
                    topToBottom ? height - 1 - y : y);
            }
        }
        return new Texture(width, height, pixels);
    }

    private static void drawSprite(Canvas canvas, Texture face, int side) {
        for (int y = 0; y < side; y++) {
            for (int x = 0; x < side; x++) {
                canvas.blend(x, y, face.sample((x + 0.5) / side, (y + 0.5) / side));
            }
        }
    }

    /**
     * The enchantment shimmer. The game scrolls a purple pattern across the item; a still picture gets one frame of
     * it, added on top of the pixels the item covers.
     */
    private static void addGlint(Canvas canvas, TextureLibrary textures, int side) {
        Optional<Texture> pattern = textures.texture(GLINT);
        for (int y = 0; y < canvas.height(); y++) {
            for (int x = 0; x < canvas.width(); x++) {
                int color = canvas.pixel(x, y);
                if ((color >>> 24) == 0) {
                    continue;
                }
                double add;
                if (pattern.isPresent()) {
                    double u = frac(2.0 * x / side + (double) y / side);
                    double v = frac(2.0 * y / side - 0.5 * x / side);
                    int texel = pattern.get().sample(u, v);
                    add = (texel >> 16 & 0xFF) / 255.0 * (texel >>> 24) / 255.0;
                } else {
                    add = 0.35;
                }
                int r = Math.min(255, (color >> 16 & 0xFF) + (int) (add * 0.5 * 255));
                int g = Math.min(255, (color >> 8 & 0xFF) + (int) (add * 0.25 * 255));
                int b = Math.min(255, (color & 0xFF) + (int) (add * 0.8 * 255));
                canvas.set(x, y, (color & 0xFF000000) | r << 16 | g << 8 | b);
            }
        }
    }

    private static double frac(double value) {
        return value - Math.floor(value);
    }

    /** The coloured bar under a damaged tool, as {@code RenderItem.renderItemOverlayIntoGUI} draws it. */
    private static void drawDurability(Canvas canvas, double damage, int scale) {
        int filled = (int) Math.round(13.0 - damage * 13.0);
        int k = (int) Math.round(255.0 - damage * 255.0);
        int bar = 0xFF000000 | (255 - k) << 16 | k << 8;
        int shadow = 0xFF000000 | (255 - k) / 4 << 16 | 16128;
        canvas.fillRect(2 * scale, 13 * scale, 13 * scale, 2 * scale, 0xFF000000);
        canvas.fillRect(2 * scale, 13 * scale, 12 * scale, scale, shadow);
        canvas.fillRect(2 * scale, 13 * scale, filled * scale, scale, bar);
    }

    /**
     * What an item's own renderer writes over its picture: white with a shadow at seven tenths of the usual size, as
     * Tinkers' Construct writes how much ammunition is left.
     */
    private static void drawLabel(Canvas canvas, MinecraftFont font, String text, int side) {
        int width = font.stringWidth(text, false);
        Canvas written = new Canvas(width + 1, 9);
        for (int pass = 0; pass < 2; pass++) { // the shadow first
            int offset = pass == 0 ? 1 : 0;
            int cursor = 0;
            for (int i = 0; i < text.length(); i++) {
                cursor += font.drawChar(written, text.charAt(i), cursor + offset, offset, 1,
                    pass == 0 ? 0x3F3F3F : 0xFFFFFF, false, false);
            }
        }
        for (int y = 0; y < side; y++) {
            for (int x = 0; x < side; x++) {
                double u = (x + 0.5) * ICON / side / 0.7 - (24 - width);
                double v = (y + 0.5) * ICON / side / 0.7 - 16;
                if (u >= 0 && v >= 0 && u < written.width() && v < written.height()) {
                    canvas.blend(x, y, written.pixel((int) u, (int) v));
                }
            }
        }
    }

    /** The stack size, white with a shadow, hanging from the bottom right corner. */
    private static void drawCount(Canvas canvas, MinecraftFont font, int count, int scale) {
        String text = String.valueOf(count);
        int x = 19 - 2 - font.stringWidth(text, false);
        int y = 6 + 3;
        for (int pass = 0; pass < 2; pass++) { // the shadow first
            int offset = pass == 0 ? 1 : 0;
            int rgb = pass == 0 ? 0x3F3F3F : 0xFFFFFF;
            int cursor = x;
            for (int i = 0; i < text.length(); i++) {
                cursor += font.drawChar(canvas, text.charAt(i), (cursor + offset) * scale, (y + offset) * scale, scale,
                    rgb, false, false);
            }
        }
    }
}
