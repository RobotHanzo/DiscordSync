package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec.Box;
import dev.robothanzo.discordsync.core.item.IconSpec.Face;
import dev.robothanzo.discordsync.core.item.IconSpec.Layer;

import java.util.ArrayList;
import java.util.List;

/**
 * The model the game draws a single chest with ({@code ModelChest}), in the position the inventory shows it: front on
 * the left. The game has no block texture for a chest, only the 64x64 sheet this model is unwrapped onto.
 *
 * <p>Also holds the two helpers every picture of such a sheet needs: {@link #textured} and {@link #rect}.
 */
final class ChestModel {

    private ChestModel() {
    }

    /**
     * @param sheet the 64x64 sheet, as {@code domain:path} under {@code textures/}
     * @param latchColumn where on the sheet's first row the latch is unwrapped: 0 in the game's own sheets
     */
    static List<Box> boxes(String sheet, int latchColumn) {
        List<Box> boxes = new ArrayList<Box>();
        boxes.add(box(sheet, 1, 0, 1, 15, 10, 15, 0, 19)); // base
        boxes.add(box(sheet, 1, 9, 1, 15, 14, 15, 0, 0)); // lid, which wins where it laps over the base
        boxes.add(box(sheet, 7, 7, 15, 9, 11, 16, latchColumn, 0));
        return boxes;
    }

    /**
     * The same chest turned a quarter to show its front on the right, as renderers do that leave out the turn the game
     * gives its own chests: its west side is on the left, and the picture of its top is turned with it.
     */
    static List<Box> frontRight(String sheet) {
        List<Box> boxes = new ArrayList<Box>();
        boxes.add(turnedBox(sheet, 1, 0, 1, 15, 10, 15, 0, 19));
        boxes.add(turnedBox(sheet, 1, 9, 1, 15, 14, 15, 0, 0));
        boxes.add(turnedBox(sheet, 7, 7, 15, 9, 11, 16, 0, 0));
        return boxes;
    }

    private static Box turnedBox(String sheet, int x0, int y0, int z0, int x1, int y1, int z1, int tx, int ty) {
        int w = x1 - x0;
        int h = y1 - y0;
        int d = z1 - z0;
        Layer layer = Layer.of(sheet);
        return Box.of(z0 / 16.0, y0 / 16.0, (16 - x1) / 16.0, z1 / 16.0, y1 / 16.0, (16 - x0) / 16.0)
            .topLeftRight(layer.turned(1), layer, layer)
            // where the top's rectangle is once the whole sheet has been turned
            .uv(Face.UP, ty / 64.0, 1 - (tx + d + w) / 64.0, (ty + d) / 64.0, 1 - (tx + d) / 64.0)
            .uv(Face.SOUTH, tx / 64.0, (ty + d) / 64.0, (tx + d) / 64.0, (ty + d + h) / 64.0)
            .uv(Face.EAST, (tx + d) / 64.0, (ty + d) / 64.0, (tx + d + w) / 64.0, (ty + d + h) / 64.0);
    }

    /**
     * A box of the model, textured as the game unwraps a model box whose corner is at {@code (tx, ty)} of the sheet.
     * The bounds are in sixteenths of a block.
     */
    private static Box box(String sheet, int x0, int y0, int z0, int x1, int y1, int z1, int tx, int ty) {
        int w = x1 - x0;
        int h = y1 - y0;
        int d = z1 - z0;
        return textured(Box.of(x0 / 16.0, y0 / 16.0, z0 / 16.0, x1 / 16.0, y1 / 16.0, z1 / 16.0), sheet, 64,
            rect(tx + d, ty, tx + d + w, ty + d),
            rect(tx + d, ty + d, tx + d + w, ty + d + h),
            rect(tx + d + w, ty + d, tx + 2 * d + w, ty + d + h));
    }

    /**
     * The box with its three visible faces (top, front on the left, side on the right) cut from a square sheet. Each
     * rectangle is in pixels, from what is drawn at the face's top left corner to what is at the opposite one.
     */
    static Box textured(Box shape, String sheet, double size, double[] top, double[] left, double[] right) {
        Layer layer = Layer.of(sheet);
        Box box = shape.topLeftRight(layer, layer, layer);
        box = box.uv(Face.UP, top[0] / size, top[1] / size, top[2] / size, top[3] / size);
        box = box.uv(Face.SOUTH, left[0] / size, left[1] / size, left[2] / size, left[3] / size);
        return box.uv(Face.EAST, right[0] / size, right[1] / size, right[2] / size, right[3] / size);
    }

    static double[] rect(double u0, double v0, double u1, double v1) {
        return new double[] {u0, v0, u1, v1};
    }
}
