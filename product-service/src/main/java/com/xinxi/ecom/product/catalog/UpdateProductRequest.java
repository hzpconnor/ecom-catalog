package com.xinxi.ecom.product.catalog;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * Body of {@code PUT /api/v1/admin/products/{productId}}.
 */
public record UpdateProductRequest(
        @NotBlank @Size(max = 200) String title,
        @Size(max = 300) String subtitle,
        @Size(max = 5000) String description,
        @NotNull UUID categoryId) {
}
