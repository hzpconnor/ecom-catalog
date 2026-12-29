package com.xinxi.ecom.product.support;

/**
 * Public URLs of the image variants, see topology.md: {@code /media/{key}} is served by nginx from
 * the SeaweedFS images bucket.
 */
public final class ImageUrls {

    public static final String PREFIX = "/media/";

    private ImageUrls() {
    }

    public static String list(String baseKey) {
        return baseKey == null ? null : PREFIX + baseKey + "/list.jpg";
    }

    public static String thumbnail(String baseKey) {
        return baseKey == null ? null : PREFIX + baseKey + "/thumb.jpg";
    }

    public static String original(String baseKey, String extension) {
        return baseKey == null ? null : PREFIX + baseKey + "/orig." + extension;
    }
}
