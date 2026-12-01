package dev.robothanzo.discordsync.core.item;

import dev.robothanzo.discordsync.core.render.TextureLibrary;

import java.io.IOException;
import java.util.List;

/**
 * Draws an item the way one family of Minecraft versions draws it. How a tooltip looks (its frame, its font) and how
 * an icon is assembled changed over the years, so a platform picks the renderer that matches its version through
 * {@link dev.robothanzo.discordsync.core.platform.ItemSupport#renderer()}.
 */
public interface ItemRenderer {

    /**
     * Renders the item. Runs on a background thread. Never returns an empty list for a renderable item; throws
     * when the textures it needs are missing.
     */
    List<RenderedImage> render(ItemSnapshot item, TextureLibrary textures, ItemRenderOptions options) throws IOException;
}
