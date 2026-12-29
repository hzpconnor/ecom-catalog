package com.xinxi.ecom.pricing.price;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code PUT /api/v1/admin/prices/skus/{skuId}}. A negative amount is rejected by the
 * service with the documented code INVALID_PRICE.
 */
public record SetPriceRequest(@NotNull Long priceCents, @Size(max = 3) String currency) {
}
