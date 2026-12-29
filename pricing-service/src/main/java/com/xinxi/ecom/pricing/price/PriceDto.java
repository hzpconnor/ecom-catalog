package com.xinxi.ecom.pricing.price;

import java.time.Instant;
import java.util.UUID;

/**
 * Response of the price endpoints, see api/pricing-service.yaml PriceDto.
 */
public record PriceDto(UUID skuId, long priceCents, String currency, Instant updatedAt) {

    public static PriceDto from(SkuPrice price) {
        return new PriceDto(price.getSkuId(), price.getPriceCents(), price.getCurrency(), price.getUpdatedAt());
    }
}
