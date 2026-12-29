package com.xinxi.ecom.product.catalog;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Map;

/**
 * Body of {@code PUT /api/v1/admin/skus/{skuId}}.
 */
public record UpdateSkuRequest(
        @NotBlank @Size(max = 64) String skuCode,
        @NotNull Map<String, String> specs,
        @NotBlank String status) {
}
