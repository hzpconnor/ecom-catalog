package com.xinxi.ecom.product.catalog;

import com.xinxi.ecom.product.support.ImageUrls;
import java.util.UUID;

/**
 * Image metadata with the three public variant URLs, see api/product-service.yaml ProductImageDto.
 */
public record ProductImageDto(
        UUID imageId,
        UUID productId,
        UUID skuId,
        String role,
        String url,
        String thumbnailUrl,
        String originalUrl,
        String contentType,
        int width,
        int height,
        long sizeBytes,
        int sortOrder) {

    public static ProductImageDto from(ProductImage image) {
        return new ProductImageDto(image.getId(), image.getProductId(), image.getSkuId(), image.getRole().name(),
                ImageUrls.list(image.getBaseKey()), ImageUrls.thumbnail(image.getBaseKey()),
                ImageUrls.original(image.getBaseKey(), image.getOriginalExt()), image.getContentType(),
                image.getWidth(), image.getHeight(), image.getSizeBytes(), image.getSortOrder());
    }
}
