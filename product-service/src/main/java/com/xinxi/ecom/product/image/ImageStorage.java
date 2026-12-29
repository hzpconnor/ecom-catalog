package com.xinxi.ecom.product.image;

/**
 * Object storage of the image variants. The production implementation writes to the SeaweedFS
 * images bucket; the integration test uses an in-memory implementation.
 */
public interface ImageStorage {

    void put(String key, byte[] content, String contentType);
}
