package com.xinxi.ecom.product.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.xinxi.ecom.commons.web.ApiException;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class ImageProcessorTest {

    private final ImageProcessor processor = new ImageProcessor(5L * 1024 * 1024);

    @Test
    void processWritesTheThreeVariantsOfAPng() throws IOException {
        byte[] uploaded = png(1600, 1200);

        ProcessedImage result = processor.process(uploaded);

        assertThat(result.baseKey()).matches("p/[0-9a-f]{64}");
        assertThat(result.extension()).isEqualTo("png");
        assertThat(result.contentType()).isEqualTo("image/png");
        assertThat(result.width()).isEqualTo(1600);
        assertThat(result.height()).isEqualTo(1200);
        assertThat(result.sizeBytes()).isEqualTo(uploaded.length);
        assertThat(result.originalKey()).isEqualTo(result.baseKey() + "/orig.png");
        assertThat(result.listKey()).isEqualTo(result.baseKey() + "/list.jpg");
        assertThat(result.thumbnailKey()).isEqualTo(result.baseKey() + "/thumb.jpg");

        BufferedImage list = ImageIO.read(new ByteArrayInputStream(result.list()));
        BufferedImage thumbnail = ImageIO.read(new ByteArrayInputStream(result.thumbnail()));
        assertThat(Math.max(list.getWidth(), list.getHeight())).isLessThanOrEqualTo(800);
        assertThat(Math.max(thumbnail.getWidth(), thumbnail.getHeight())).isLessThanOrEqualTo(200);
        assertThat(list.getWidth()).isGreaterThan(thumbnail.getWidth());
    }

    @Test
    void processKeepsASmallImageAtItsSize() throws IOException {
        ProcessedImage result = processor.process(png(120, 90));

        BufferedImage list = ImageIO.read(new ByteArrayInputStream(result.list()));
        assertThat(list.getWidth()).isEqualTo(120);
        assertThat(list.getHeight()).isEqualTo(90);
    }

    @Test
    void processStripsTheExifSegmentOfAJpeg() throws IOException {
        byte[] uploaded = jpegWithExif();

        ProcessedImage result = processor.process(uploaded);

        assertThat(result.extension()).isEqualTo("jpg");
        assertThat(contains(result.original(), "Exif".getBytes(StandardCharsets.US_ASCII))).isFalse();
        assertThat(contains(uploaded, "Exif".getBytes(StandardCharsets.US_ASCII))).isTrue();
        assertThat(ImageIO.read(new ByteArrayInputStream(result.original()))).isNotNull();
    }

    @Test
    void processRejectsAFileThatIsNotAnImage() {
        byte[] uploaded = "this is definitely not an image at all".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> processor.process(uploaded))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code()).isEqualTo("INVALID_IMAGE"));
    }

    @Test
    void processRejectsAnEmptyFile() {
        assertThatThrownBy(() -> processor.process(new byte[0]))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code()).isEqualTo("INVALID_IMAGE"));
    }

    @Test
    void processRejectsAFileThatIsTooLarge() {
        byte[] uploaded = new byte[5 * 1024 * 1024 + 1];

        assertThatThrownBy(() -> processor.process(uploaded))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> {
                    ApiException exception = (ApiException) thrown;
                    assertThat(exception.code()).isEqualTo("IMAGE_TOO_LARGE");
                    assertThat(exception.status().value()).isEqualTo(413);
                });
    }

    private static byte[] png(int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(Color.BLUE);
        graphics.fillRect(0, 0, width, height);
        graphics.dispose();
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        ImageIO.write(image, "png", buffer);
        return buffer.toByteArray();
    }

    private static byte[] jpegWithExif() throws IOException {
        BufferedImage image = new BufferedImage(200, 200, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(Color.RED);
        graphics.fillRect(0, 0, 200, 200);
        graphics.dispose();
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        ImageIO.write(image, "jpeg", buffer);
        byte[] jpeg = buffer.toByteArray();

        byte[] payload = new byte[16];
        System.arraycopy("Exif".getBytes(StandardCharsets.US_ASCII), 0, payload, 0, 4);
        payload[4] = 0;
        payload[5] = 0;
        byte[] segment = new byte[4 + payload.length];
        segment[0] = (byte) 0xFF;
        segment[1] = (byte) 0xE1;
        segment[2] = (byte) ((payload.length + 2) >> 8);
        segment[3] = (byte) ((payload.length + 2) & 0xFF);
        System.arraycopy(payload, 0, segment, 4, payload.length);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(jpeg, 0, 2);
        out.write(segment);
        out.write(jpeg, 2, jpeg.length - 2);
        return out.toByteArray();
    }

    private static boolean contains(byte[] haystack, byte[] needle) {
        for (int i = 0; i + needle.length <= haystack.length; i++) {
            if (Arrays.equals(Arrays.copyOfRange(haystack, i, i + needle.length), needle)) {
                return true;
            }
        }
        return false;
    }
}
