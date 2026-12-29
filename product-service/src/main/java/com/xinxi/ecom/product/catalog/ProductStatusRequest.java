package com.xinxi.ecom.product.catalog;

import jakarta.validation.constraints.NotBlank;

/**
 * Body of {@code PATCH /api/v1/admin/products/{productId}/status}.
 */
public record ProductStatusRequest(@NotBlank String status) {
}
