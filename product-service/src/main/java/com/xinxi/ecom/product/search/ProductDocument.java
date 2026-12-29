package com.xinxi.ecom.product.search;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Document of the Elasticsearch index ecom-products. It holds searchable text and filter fields
 * only, never prices (topology.md); the BFF enriches results with pricing-service.
 */
public record ProductDocument(
        UUID productId,
        String title,
        String subtitle,
        String description,
        UUID categoryId,
        String categoryName,
        String status,
        String mainImageKey,
        List<UUID> skuIds,
        List<String> skuCodes,
        String skuSpecsText,
        List<String> skuStatuses,
        Instant createdAt,
        Instant updatedAt) {
}
