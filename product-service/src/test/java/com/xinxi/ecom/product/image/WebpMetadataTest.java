package com.xinxi.ecom.product.image;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class WebpMetadataTest {

    @Test
    void stripRemovesExifAndXmpChunksAndClearsTheFlags() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes("RIFF".getBytes(StandardCharsets.US_ASCII));
        out.writeBytes(new byte[] {0, 0, 0, 0});
        out.writeBytes("WEBP".getBytes(StandardCharsets.US_ASCII));
        writeChunk(out, "VP8X", new byte[] {0x0C, 0, 0, 0});
        writeChunk(out, "EXIF", new byte[] {1, 2, 3, 4});
        writeChunk(out, "XMP ", new byte[] {5, 6, 7, 8});
        writeChunk(out, "VP8 ", new byte[] {9, 10, 11, 12});
        byte[] webp = out.toByteArray();

        byte[] stripped = WebpMetadata.strip(webp);

        assertThat(new String(stripped, 0, 4, StandardCharsets.US_ASCII)).isEqualTo("RIFF");
        assertThat(new String(stripped, 8, 4, StandardCharsets.US_ASCII)).isEqualTo("WEBP");
        assertThat(new String(stripped, StandardCharsets.US_ASCII)).doesNotContain("EXIF").doesNotContain("XMP ");
        assertThat(new String(stripped, StandardCharsets.US_ASCII)).contains("VP8X").contains("VP8 ");
        // the flags byte of VP8X no longer announces EXIF or XMP
        assertThat(stripped[20] & 0x0C).isZero();
        // the RIFF size field matches the new length
        int size = (stripped[4] & 0xFF) | ((stripped[5] & 0xFF) << 8) | ((stripped[6] & 0xFF) << 16)
                | ((stripped[7] & 0xFF) << 24);
        assertThat(size).isEqualTo(stripped.length - 8);
    }

    @Test
    void stripKeepsAFileWithoutMetadata() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes("RIFF".getBytes(StandardCharsets.US_ASCII));
        out.writeBytes(new byte[] {0, 0, 0, 0});
        out.writeBytes("WEBP".getBytes(StandardCharsets.US_ASCII));
        writeChunk(out, "VP8 ", new byte[] {9, 10, 11, 12});
        byte[] webp = out.toByteArray();

        assertThat(WebpMetadata.strip(webp)).hasSize(webp.length);
    }

    private static void writeChunk(ByteArrayOutputStream out, String fourCc, byte[] payload) {
        out.writeBytes(fourCc.getBytes(StandardCharsets.US_ASCII));
        int size = payload.length;
        out.write(size & 0xFF);
        out.write((size >> 8) & 0xFF);
        out.write((size >> 16) & 0xFF);
        out.write((size >> 24) & 0xFF);
        out.writeBytes(payload);
        if (size % 2 == 1) {
            out.write(0);
        }
    }
}
