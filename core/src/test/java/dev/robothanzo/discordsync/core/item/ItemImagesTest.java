package dev.robothanzo.discordsync.core.item;

import dev.robothanzo.discordsync.core.assets.AssetManager;
import dev.robothanzo.discordsync.core.config.Options;
import dev.robothanzo.discordsync.core.discord.OutgoingMessage;
import dev.robothanzo.discordsync.core.platform.ItemSupport;
import dev.robothanzo.discordsync.core.platform.PlatformPlayer;
import dev.robothanzo.discordsync.core.render.TextureLibrary;
import dev.robothanzo.discordsync.core.testsupport.FakeHttp;
import dev.robothanzo.discordsync.core.testsupport.FakePlatform;
import dev.robothanzo.discordsync.core.testsupport.MemoryAssets;
import dev.robothanzo.discordsync.core.testsupport.TestConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class ItemImagesTest {

    @TempDir
    Path dir;

    private TestConfig config;
    private FakePlatform platform;
    private AssetManager assets;
    private ItemImages images;
    private final AtomicInteger renders = new AtomicInteger();
    private volatile boolean explode;

    /** Counts renders and delegates to the real classic renderer unless told to fail. */
    private final ItemSupport support = new ItemSupport() {
        @Override
        public Optional<ItemSnapshot> heldItem(PlatformPlayer player) {
            return Optional.empty();
        }

        @Override
        public ItemRenderer renderer() {
            return new ItemRenderer() {
                @Override
                public List<RenderedImage> render(ItemSnapshot item, TextureLibrary textures, ItemRenderOptions options)
                    throws IOException {
                    renders.incrementAndGet();
                    if (explode) {
                        throw new IOException("kaboom");
                    }
                    return new ClassicItemRenderer().render(item, textures, options);
                }
            };
        }
    };

    @BeforeEach
    void setUp() throws Exception {
        config = new TestConfig();
        config.set(Options.ASSETS_DOWNLOAD, false);
        platform = new FakePlatform(dir);
        platform.items = support;
        platform.mods = new MemoryAssets().font().texture("minecraft:items/sword", 16, 16, 0xFFFF0000);
        assets = new AssetManager(platform, config, new FakeHttp());
        images = new ItemImages(config, assets, platform.log);
        assets.refresh();
        awaitLibrary();
    }

    @AfterEach
    void tearDown() {
        images.shutdown();
        assets.shutdown();
    }

    private void awaitLibrary() throws Exception {
        long deadline = System.currentTimeMillis() + 5000;
        while (!assets.library().isPresent() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }
    }

    private static ItemSnapshot sword() {
        return ItemSnapshot.builder("minecraft:diamond_sword", "Sword").tooltipLine("§bSword")
            .icon(IconSpec.sprite(IconSpec.Layer.of("minecraft:items/sword"))).build();
    }

    private List<OutgoingMessage.Attachment> render(ItemSnapshot item) throws Exception {
        return images.render(support, item).get(5, TimeUnit.SECONDS);
    }

    @Test
    void producesPngFilesForADrawableItem() throws Exception {
        List<OutgoingMessage.Attachment> files = render(sword());

        assertThat(files).hasSize(1);
        assertThat(files.get(0).name()).isEqualTo("item-tooltip.png");
        assertThat(files.get(0).data()).startsWith((byte) 0x89, (byte) 'P', (byte) 'N', (byte) 'G');
    }

    @Test
    void theSameItemIsDrawnOnlyOnce() throws Exception {
        List<OutgoingMessage.Attachment> first = render(sword());
        List<OutgoingMessage.Attachment> second = render(sword());

        assertThat(renders.get()).isEqualTo(1);
        assertThat(second).isSameAs(first);
    }

    @Test
    void refreshRendersItemsAgainUsingTheNewTextures() throws Exception {
        List<OutgoingMessage.Attachment> first = render(sword());
        platform.mods = new MemoryAssets().font().texture("minecraft:items/sword", 16, 16, 0xFF00FF00);
        assets.refresh();
        awaitLibrary();

        List<OutgoingMessage.Attachment> second = render(sword());

        assertThat(renders.get()).isEqualTo(2);
        assertThat(second.get(0).data()).isNotEqualTo(first.get(0).data());
    }

    @Test
    void aDifferentItemOrDifferentSettingsAreDrawnAgain() throws Exception {
        render(sword());
        render(ItemSnapshot.builder("minecraft:diamond_sword", "Sword").count(5).tooltipLine("§bSword")
            .icon(IconSpec.sprite(IconSpec.Layer.of("minecraft:items/sword"))).build());
        config.set(Options.ITEMS_COMBINE, false);
        List<OutgoingMessage.Attachment> separate = render(sword());

        assertThat(renders.get()).isEqualTo(3);
        assertThat(separate).extracting(OutgoingMessage.Attachment::name).containsExactly("item.png", "tooltip.png");
    }

    @Test
    void disablingThePicturesSendsNothingAndDrawsNothing() throws Exception {
        config.set(Options.ITEMS_DISCORD_IMAGES, false);

        assertThat(render(sword())).isEmpty();
        assertThat(renders.get()).isZero();
    }

    @Test
    void anIconAndTooltipBothTurnedOffMeansNoPictures() throws Exception {
        config.set(Options.ITEMS_ICON, false);
        config.set(Options.ITEMS_TOOLTIP, false);

        assertThat(render(sword())).isEmpty();
    }

    @Test
    void aFailingRendererNeverBreaksTheMessage() throws Exception {
        explode = true;

        assertThat(render(sword())).isEmpty();
        assertThat(platform.log.warnings).anyMatch(w -> w.contains("Could not draw minecraft:diamond_sword")
            && w.contains("kaboom"));
    }

    @Test
    void repeatedFailuresDoNotFloodTheLog() throws Exception {
        explode = true;

        render(sword());
        render(ItemSnapshot.builder("minecraft:other", "Other").tooltipLine("x").build());
        render(ItemSnapshot.builder("minecraft:third", "Third").tooltipLine("y").build());

        assertThat(platform.log.warnings).filteredOn(w -> w.startsWith("Could not draw")).hasSize(1);
    }

    @Test
    void whileTheTexturesAreNotReadyTheMessageGoesOutWithoutPictures() throws Exception {
        FakePlatform empty = new FakePlatform(dir);
        empty.items = support;
        AssetManager notReady = new AssetManager(empty, config, new FakeHttp()); // never refreshed
        ItemImages waiting = new ItemImages(config, notReady, empty.log);
        try {
            assertThat(waiting.render(support, sword()).get(5, TimeUnit.SECONDS)).isEqualTo(Collections.emptyList());
        } finally {
            waiting.shutdown();
            notReady.shutdown();
        }
    }
}
