package com.xinxi.ecom.product.catalog;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Body of {@code POST /api/v1/admin/products}: a DRAFT product with its SKUs.
 */
public record CreateProductRequest(
        @NotBlank @Size(max = 200) String title,
        @Size(max = 300) String subtitle,
        @Size(max = 5000) String description,
        @NotNull UUID categoryId,
        @NotEmpty @Size(max = 50) @Valid List<NewSku> skus) {

    public record NewSku(@NotBlank @Size(max = 64) String skuCode, @NotNull Map<String, String> specs) {
    }
}
