package com.xinxi.ecom.product.image;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Removes the EXIF and XMP chunks of a WebP container. Used when no WebP encoder is available, so
 * that the original variant never carries metadata even though it cannot be re-encoded.
 */
public final class WebpMetadata {

    private static final int EXIF_FLAG = 0x08;
    private static final int XMP_FLAG = 0x04;

    private WebpMetadata() {
    }

    public static byte[] strip(byte[] data) {
        if (data.length < 12) {
            return data;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(data.length);
        out.write(data, 0, 12);
        int flagsIndex = -1;
        int offset = 12;
        while (offset + 8 <= data.length) {
            String fourCc = new String(data, offset, 4, StandardCharsets.US_ASCII);
            int size = readLittleEndian(data, offset + 4);
            int payloadStart = offset + 8;
            int payloadEnd = Math.min(payloadStart + size, data.length);
            int payloadLength = payloadEnd - payloadStart;
            if (!"EXIF".equals(fourCc) && !"XMP ".equals(fourCc)) {
                out.write(data, offset, 8);
                out.write(data, payloadStart, payloadLength);
                if ("VP8X".equals(fourCc) && payloadLength >= 1) {
                    flagsIndex = out.size() - payloadLength;
                }
                if (size % 2 == 1 && payloadEnd < data.length) {
                    out.write(0);
                }
            }
            offset = payloadEnd + (size % 2 == 1 ? 1 : 0);
        }
        byte[] result = out.toByteArray();
        if (flagsIndex >= 0) {
            result[flagsIndex] = (byte) (result[flagsIndex] & ~(EXIF_FLAG | XMP_FLAG));
        }
        writeLittleEndian(result, 4, result.length - 8);
        return result;
    }

    private static int readLittleEndian(byte[] data, int offset) {
        return (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8)
                | ((data[offset + 2] & 0xFF) << 16) | ((data[offset + 3] & 0xFF) << 24);
    }

    private static void writeLittleEndian(byte[] data, int offset, int value) {
        data[offset] = (byte) (value & 0xFF);
        data[offset + 1] = (byte) ((value >> 8) & 0xFF);
        data[offset + 2] = (byte) ((value >> 16) & 0xFF);
        data[offset + 3] = (byte) ((value >> 24) & 0xFF);
    }
}
