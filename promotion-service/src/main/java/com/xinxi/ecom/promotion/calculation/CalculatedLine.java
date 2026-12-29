package com.xinxi.ecom.promotion.calculation;

import java.util.UUID;

/**
 * One line of a calculation result, see api/promotion-service.yaml CalculatedLine.
 */
public record CalculatedLine(
        UUID skuId,
        int quantity,
        long unitPriceCents,
        long lineTotalCents,
        long lineDiscountCents,
        long linePayableCents) {
}
