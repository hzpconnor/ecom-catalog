package com.xinxi.ecom.product.catalog;

import java.time.Instant;
import java.util.UUID;

/**
 * One item of a product page, see api/product-service.yaml ProductSummary.
 */
public record ProductSummary(
        UUID productId,
        String title,
        String subtitle,
        UUID categoryId,
        String categoryName,
        String mainImageUrl,
        String status,
        Instant createdAt) {
}
