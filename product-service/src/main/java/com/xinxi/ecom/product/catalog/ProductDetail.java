package com.xinxi.ecom.product.catalog;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Full product with images and SKUs, see api/product-service.yaml ProductDetail.
 */
public record ProductDetail(
        UUID productId,
        String title,
        String subtitle,
        String description,
        UUID categoryId,
        String categoryName,
        String status,
        List<ProductImageDto> images,
        List<SkuDto> skus,
        Instant createdAt,
        Instant updatedAt) {
}
