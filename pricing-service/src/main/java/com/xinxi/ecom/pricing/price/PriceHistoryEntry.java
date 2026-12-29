package com.xinxi.ecom.pricing.price;

import java.time.Instant;
import java.util.UUID;

/**
 * One entry of the price history, see api/pricing-service.yaml PriceHistoryEntry.
 */
public record PriceHistoryEntry(
        UUID id,
        UUID skuId,
        long priceCents,
        String currency,
        String changedBy,
        Instant effectiveAt) {

    public static PriceHistoryEntry from(PriceHistory history) {
        return new PriceHistoryEntry(history.getId(), history.getSkuId(), history.getPriceCents(),
                history.getCurrency(), history.getChangedBy(), history.getEffectiveAt());
    }
}
