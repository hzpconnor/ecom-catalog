package com.xinxi.ecom.product.image;

import com.xinxi.ecom.commons.web.ApiException;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Iterator;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import net.coobird.thumbnailator.Thumbnails;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Validates an uploaded image and produces the three variants. Re-encoding is what strips the EXIF
 * metadata: the decoded pixels are written into a fresh image and encoded again.
 */
@Component
public class ImageProcessor {

    private static final int LIST_MAX_PIXELS = 800;
    private static final int THUMBNAIL_MAX_PIXELS = 200;
    private static final float JPEG_QUALITY = 0.85f;

    private final long maxBytes;

    public ImageProcessor(@Value("${ecom.product.image.max-bytes:5242880}") long maxBytes) {
        this.maxBytes = maxBytes;
    }

    public ProcessedImage process(byte[] uploaded) {
        if (uploaded == null || uploaded.length == 0) {
            throw ApiException.badRequest("INVALID_IMAGE", "The uploaded file is empty");
        }
        if (uploaded.length > maxBytes) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "IMAGE_TOO_LARGE", "Image too large",
                    "An uploaded image must not exceed " + maxBytes + " bytes");
        }
        ImageFormat format = ImageFormat.detect(uploaded);
        BufferedImage source = decode(uploaded);
        BufferedImage opaque = toOpaque(source);
        try {
            byte[] original = encodeOriginal(uploaded, source, format);
            byte[] list = resize(opaque, LIST_MAX_PIXELS);
            byte[] thumbnail = resize(opaque, THUMBNAIL_MAX_PIXELS);
            return new ProcessedImage(baseKey(uploaded), format.extension(), format.contentType(),
                    source.getWidth(), source.getHeight(), uploaded.length, original, list, thumbnail);
        } catch (IOException e) {
            throw ApiException.badRequest("INVALID_IMAGE", "The uploaded image could not be processed");
        }
    }

    /**
     * Fits the image into a box of maxPixels; an image that already fits is only re-encoded, so a
     * small upload is never enlarged.
     */
    private byte[] resize(BufferedImage source, int maxPixels) throws IOException {
        if (Math.max(source.getWidth(), source.getHeight()) <= maxPixels) {
            return encode(source, "jpeg", JPEG_QUALITY);
        }
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        Thumbnails.of(source)
                .size(maxPixels, maxPixels)
                .outputFormat("jpg")
                .outputQuality(JPEG_QUALITY)
                .toOutputStream(buffer);
        return buffer.toByteArray();
    }

    private BufferedImage decode(byte[] uploaded) {
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(uploaded));
            if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0) {
                throw ApiException.badRequest("INVALID_IMAGE", "The uploaded file is not a readable image");
            }
            return image;
        } catch (IOException e) {
            throw ApiException.badRequest("INVALID_IMAGE", "The uploaded file is not a readable image");
        }
    }

    private byte[] encodeOriginal(byte[] uploaded, BufferedImage source, ImageFormat format) throws IOException {
        return switch (format) {
            case JPEG -> encode(source, "jpeg", JPEG_QUALITY);
            case PNG -> encode(source, "png", 1.0f);
            case WEBP -> {
                byte[] encoded = encodeOrNull(source, "webp");
                yield encoded != null ? encoded : WebpMetadata.strip(uploaded);
            }
        };
    }

    private byte[] encode(BufferedImage image, String formatName, float quality) throws IOException {
        byte[] encoded = encodeOrNull(image, formatName, quality);
        if (encoded == null) {
            throw ApiException.badRequest("INVALID_IMAGE", "No encoder available for " + formatName);
        }
        return encoded;
    }

    private byte[] encodeOrNull(BufferedImage image, String formatName) throws IOException {
        return encodeOrNull(image, formatName, JPEG_QUALITY);
    }

    private byte[] encodeOrNull(BufferedImage image, String formatName, float quality) throws IOException {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName(formatName);
        if (!writers.hasNext()) {
            return null;
        }
        ImageWriter writer = writers.next();
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (ImageOutputStream output = ImageIO.createImageOutputStream(buffer)) {
            writer.setOutput(output);
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (param.canWriteCompressed()) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(quality);
            }
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
        return buffer.toByteArray();
    }

    /**
     * JPEG cannot store transparency, so the variants are drawn on a white background.
     */
    private BufferedImage toOpaque(BufferedImage source) {
        if (source.getType() == BufferedImage.TYPE_INT_RGB) {
            return source;
        }
        BufferedImage target = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = target.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, target.getWidth(), target.getHeight());
            graphics.drawImage(source, 0, 0, null);
        } finally {
            graphics.dispose();
        }
        return target;
    }

    private static String baseKey(byte[] uploaded) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return "p/" + HexFormat.of().formatHex(digest.digest(uploaded));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
