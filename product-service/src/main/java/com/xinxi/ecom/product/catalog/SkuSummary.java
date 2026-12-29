package com.xinxi.ecom.product.catalog;

import java.util.Map;
import java.util.UUID;

/**
 * Snapshot of a SKU for cart, checkout and order lines, see api/product-service.yaml SkuSummary.
 */
public record SkuSummary(
        UUID skuId,
        UUID productId,
        String productTitle,
        String skuCode,
        Map<String, String> specs,
        String imageUrl,
        String productStatus,
        String skuStatus) {
}
