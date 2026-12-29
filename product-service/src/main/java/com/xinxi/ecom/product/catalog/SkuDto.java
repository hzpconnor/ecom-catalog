package com.xinxi.ecom.product.catalog;

import com.xinxi.ecom.product.support.SpecsJson;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * SKU as returned by the product detail and the admin endpoints, see api/product-service.yaml SkuDto.
 */
public record SkuDto(
        UUID skuId,
        UUID productId,
        String skuCode,
        Map<String, String> specs,
        String status,
        Instant createdAt,
        Instant updatedAt) {

    public static SkuDto from(Sku sku, SpecsJson specsJson) {
        return new SkuDto(sku.getId(), sku.getProductId(), sku.getSkuCode(), specsJson.read(sku.getSpecs()),
                sku.getStatus().name(), sku.getCreatedAt(), sku.getUpdatedAt());
    }
}
