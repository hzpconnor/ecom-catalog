package com.xinxi.ecom.product.catalog;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Map;

/**
 * Body of {@code POST /api/v1/admin/products/{productId}/skus}.
 */
public record CreateSkuRequest(@NotBlank @Size(max = 64) String skuCode, @NotNull Map<String, String> specs) {
}
