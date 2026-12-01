package dev.robothanzo.discordsync.core.render;

import dev.robothanzo.discordsync.core.testsupport.MemoryAssets;
import dev.robothanzo.discordsync.core.text.McColor;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TooltipPainterTest {

    private static TooltipPainter painter() throws Exception {
        return new TooltipPainter(new TextureLibrary(new MemoryAssets().font()).font());
    }

    // ------------------------------------------------------------------ parsing

    @Test
    void colorCodesSplitALineIntoStyledRuns() {
        List<TooltipPainter.Run> runs = TooltipPainter.parse("§aGreen§r plain §lBold");

        assertThat(runs).hasSize(3);
        assertThat(runs.get(0).text).isEqualTo("Green");
        assertThat(runs.get(0).rgb).isEqualTo(McColor.GREEN.rgb());
        assertThat(runs.get(1).text).isEqualTo(" plain ");
        assertThat(runs.get(1).rgb).isEqualTo(0xFFFFFF);
        assertThat(runs.get(2).bold).isTrue();
    }

    @Test
    void aColorCodeResetsTheStylesLikeTheGameDoes() {
        List<TooltipPainter.Run> runs = TooltipPainter.parse("§l§oBoldItalic§cRed");

        assertThat(runs.get(0).bold).isTrue();
        assertThat(runs.get(0).italic).isTrue();
        assertThat(runs.get(1).bold).isFalse();
        assertThat(runs.get(1).italic).isFalse();
    }

    @Test
    void underlineStrikeAndObfuscationAreHandled() {
        List<TooltipPainter.Run> runs = TooltipPainter.parse("§nU§mS§kO");

        assertThat(runs.get(0).underline).isTrue();
        assertThat(runs.get(1).strike).isTrue();
        assertThat(runs.get(1).underline).as("styles accumulate until a color or reset").isTrue();
        assertThat(runs.get(2).text).isEqualTo("O");
    }

    @Test
    void anUnknownCodeResetsToWhiteLikeVanilla() {
        List<TooltipPainter.Run> runs = TooltipPainter.parse("§cRed§zAfter");

        assertThat(runs.get(1).rgb).isEqualTo(0xFFFFFF);
    }

    @Test
    void ampersandsAreJustTextBecauseLoreIsFreeText() {
        List<TooltipPainter.Run> runs = TooltipPainter.parse("R&D &c stays");

        assertThat(runs).hasSize(1);
        assertThat(runs.get(0).text).isEqualTo("R&D &c stays");
    }

    @Test
    void aTrailingSectionSignIsJustACharacter() {
        List<TooltipPainter.Run> runs = TooltipPainter.parse("end§");

        assertThat(runs.get(0).text).isEqualTo("end§");
    }

    // ------------------------------------------------------------------ layout and drawing

    @Test
    void oneLineIsEightPixelsTallPlusTheFrame() throws Exception {
        Canvas canvas = painter().paint(Collections.singletonList("AB"), 1);

        assertThat(canvas.width()).isEqualTo(12 + 8);
        assertThat(canvas.height()).isEqualTo(8 + 8);
    }

    @Test
    void laterLinesAddAGapAfterTheTitleAndTenPixelsEach() throws Exception {
        Canvas canvas = painter().paint(Arrays.asList("A", "B", "C"), 1);

        assertThat(canvas.height()).isEqualTo(8 + 2 + 20 + 8);
    }

    @Test
    void anEmptyLineStillTakesARow() throws Exception {
        assertThat(painter().paint(Arrays.asList("A", "", "B"), 1).height())
            .isEqualTo(painter().paint(Arrays.asList("A", "X", "B"), 1).height());
    }

    @Test
    void theWidestLineSetsTheWidth() throws Exception {
        Canvas canvas = painter().paint(Arrays.asList("A", "ABCD", "AB"), 1);

        assertThat(canvas.width()).isEqualTo(24 + 8);
    }

    @Test
    void everythingScalesTogether() throws Exception {
        Canvas one = painter().paint(Collections.singletonList("AB"), 1);
        Canvas three = painter().paint(Collections.singletonList("AB"), 3);

        assertThat(three.width()).isEqualTo(one.width() * 3);
        assertThat(three.height()).isEqualTo(one.height() * 3);
    }

    @Test
    void theBackgroundIsTheDarkNearlyOpaqueColorAndTheOuterCornersAreClear() throws Exception {
        Canvas canvas = painter().paint(Collections.singletonList("AB"), 1);

        assertThat(canvas.pixel(2, 2)).isEqualTo(0xF0100010);
        assertThat(canvas.pixel(0, 0)).isZero();
        assertThat(canvas.pixel(canvas.width() - 1, canvas.height() - 1)).isZero();
    }

    @Test
    void theFrameIsThePurpleGradient() throws Exception {
        Canvas canvas = painter().paint(Collections.singletonList("AB"), 1);

        int top = canvas.pixel(8, 1);                      // top border row, over the background
        int bottom = canvas.pixel(8, canvas.height() - 2); // bottom border row

        assertThat(top).isNotEqualTo(0xF0100010);
        assertThat(top >> 16 & 0xFF).isLessThan(top & 0xFF); // bluish purple: blue beats red
        assertThat(bottom >> 16 & 0xFF).as("the frame is darker at the bottom").isLessThan(top >> 16 & 0xFF);
    }

    @Test
    void textIsDrawnInItsColorOverAShadow() throws Exception {
        Canvas canvas = painter().paint(Collections.singletonList("§cA"), 1);

        assertThat(canvas.pixel(4, 4)).isEqualTo(0xFFFF5555);
        // The shadow is the color at quarter brightness, one pixel down and right: visible on the last row and column.
        assertThat(canvas.pixel(9, 11)).isEqualTo(0xFF3F1515);
    }

    @Test
    void aTooLongLineIsCutWithAnEllipsis() throws Exception {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            sb.append('A');
        }

        Canvas canvas = painter().paint(Collections.singletonList(sb.toString()), 1);

        assertThat(canvas.width()).isLessThanOrEqualTo(300 + 8);
        assertThat(canvas.width()).isGreaterThan(250);
    }

    @Test
    void boldTextIsWider() throws Exception {
        assertThat(painter().paint(Collections.singletonList("§lAB"), 1).width())
            .isEqualTo(painter().paint(Collections.singletonList("AB"), 1).width() + 2);
    }
}
