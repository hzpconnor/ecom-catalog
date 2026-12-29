package com.xinxi.ecom.product.image;

/**
 * Result of {@link ImageProcessor#process(byte[])}: the content addressed base key and the three
 * variants that are written to the images bucket.
 *
 * @param baseKey      {@code p/{sha256}} of the uploaded bytes
 * @param extension    extension of the original variant, jpg, png or webp
 * @param contentType  content type of the original variant
 * @param width        width of the uploaded image
 * @param height       height of the uploaded image
 * @param sizeBytes    size of the uploaded bytes
 * @param original     re-encoded original variant without EXIF
 * @param list         jpeg variant, at most 800 px
 * @param thumbnail    jpeg variant, at most 200 px
 */
public record ProcessedImage(
        String baseKey,
        String extension,
        String contentType,
        int width,
        int height,
        long sizeBytes,
        byte[] original,
        byte[] list,
        byte[] thumbnail) {

    public String originalKey() {
        return baseKey + "/orig." + extension;
    }

    public String listKey() {
        return baseKey + "/list.jpg";
    }

    public String thumbnailKey() {
        return baseKey + "/thumb.jpg";
    }
}
