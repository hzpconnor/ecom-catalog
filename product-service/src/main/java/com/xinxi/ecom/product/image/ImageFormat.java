package com.xinxi.ecom.product.image;

import com.xinxi.ecom.commons.web.ApiException;
import java.nio.charset.StandardCharsets;

/**
 * Supported upload formats, detected from the magic bytes of the file and not from the declared
 * content type.
 */
public enum ImageFormat {

    JPEG("jpg", "image/jpeg", "jpeg"),
    PNG("png", "image/png", "png"),
    WEBP("webp", "image/webp", "webp");

    private final String extension;
    private final String contentType;
    private final String imageIoName;

    ImageFormat(String extension, String contentType, String imageIoName) {
        this.extension = extension;
        this.contentType = contentType;
        this.imageIoName = imageIoName;
    }

    public String extension() {
        return extension;
    }

    public String contentType() {
        return contentType;
    }

    public String imageIoName() {
        return imageIoName;
    }

    public static ImageFormat detect(byte[] data) {
        if (data == null || data.length < 12) {
            throw invalid();
        }
        if ((data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8 && (data[2] & 0xFF) == 0xFF) {
            return JPEG;
        }
        if ((data[0] & 0xFF) == 0x89 && data[1] == 0x50 && data[2] == 0x4E && data[3] == 0x47
                && (data[4] & 0xFF) == 0x0D && (data[5] & 0xFF) == 0x0A && (data[6] & 0xFF) == 0x1A
                && (data[7] & 0xFF) == 0x0A) {
            return PNG;
        }
        String riff = new String(data, 0, 4, StandardCharsets.US_ASCII);
        String webp = new String(data, 8, 4, StandardCharsets.US_ASCII);
        if ("RIFF".equals(riff) && "WEBP".equals(webp)) {
            return WEBP;
        }
        throw invalid();
    }

    private static ApiException invalid() {
        return ApiException.badRequest("INVALID_IMAGE", "Only jpg, png and webp images are supported");
    }
}
