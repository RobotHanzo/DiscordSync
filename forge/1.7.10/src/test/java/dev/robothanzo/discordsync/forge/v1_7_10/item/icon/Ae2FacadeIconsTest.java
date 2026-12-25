package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.core.item.IconSpec.Box;
import dev.robothanzo.discordsync.core.item.IconSpec.Face;
import dev.robothanzo.discordsync.core.item.IconSpec.Layer;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class Ae2FacadeIconsTest {

    private final List<Layer> host = Collections.singletonList(Layer.of("minecraft:blocks/stone"));

    @Test
    void theFacadeIsAThinPanelOfTheBlockWithTheCableAnchorBehindIt() {
        IconSpec facade = Ae2FacadeIcons.of(host);

        assertThat(facade.kind()).isEqualTo(IconSpec.Kind.MODEL);
        assertThat(facade.boxes()).hasSize(2);
        Box anchor = facade.boxes().get(0);
        assertThat(anchor.layers(Face.SOUTH).get(0).candidates()).containsExactly(Ae2FacadeIcons.ANCHOR_TEXTURE);
        Box panel = facade.boxes().get(1);
        assertThat(panel.z1() - panel.z0()).isEqualTo(2.0 / 16);
        // the item renderer draws it 1.2 times as wide and as tall as a block
        assertThat(panel.x1()).isEqualTo(1.2);
        assertThat(panel.y1()).isEqualTo(1.2);
        for (Face face : new Face[] {Face.UP, Face.SOUTH, Face.EAST}) {
            assertThat(panel.layers(face)).isEqualTo(host);
        }
        // the picture is still cut as for the unscaled box
        assertThat(panel.uv(Face.SOUTH).u1()).isEqualTo(1.0);
    }
}
