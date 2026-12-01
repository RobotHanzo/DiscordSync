package dev.robothanzo.discordsync.core.discord;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DiscordMessageAttachmentTest {

    private static boolean image(String name, String type) {
        return new DiscordMessage.Attachment(name, "https://cdn.discordapp.com/" + name, type, 10).isMapImage();
    }

    @Test
    void theFormatsJavaCanReadAreMapImages() {
        for (String name : new String[] {"a.png", "A.PNG", "photo.jpg", "photo.JPEG", "x.gif", "y.bmp"}) {
            assertThat(image(name, null)).as(name).isTrue();
        }
    }

    @Test
    void otherFilesAreNot() {
        for (String name : new String[] {"a.webp", "doc.pdf", "movie.mp4", "diagram.svg", "noextension", "png", "x.png.exe"}) {
            assertThat(image(name, "application/octet-stream")).as(name).isFalse();
        }
    }

    @Test
    void theContentTypeDecidesWhenTheNameHasNoUsableExtension() {
        assertThat(image("blob", "image/png")).isTrue();
        assertThat(image("blob", "image/jpeg")).isTrue();
        assertThat(image("blob", "image/webp")).isFalse();
        assertThat(image("blob", null)).isFalse();
    }

    @Test
    void theTwoArgumentConstructorStillWorksAndSizeIsUnknown() {
        DiscordMessage.Attachment attachment = new DiscordMessage.Attachment("cat.png", "https://cdn.discordapp.com/cat.png");

        assertThat(attachment.size()).isEqualTo(-1);
        assertThat(attachment.contentType()).isNull();
        assertThat(attachment.isMapImage()).isTrue();
    }
}
