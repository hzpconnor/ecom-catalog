package com.xinxi.ecom.product.catalog;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/**
 * Body of {@code POST /api/v1/products/summaries}.
 */
public record SkuIdsRequest(@NotEmpty @Size(max = 200) List<UUID> skuIds) {
}
