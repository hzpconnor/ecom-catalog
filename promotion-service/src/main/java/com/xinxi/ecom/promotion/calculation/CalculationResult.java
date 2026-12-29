package com.xinxi.ecom.promotion.calculation;

import java.util.List;

/**
 * Authoritative totals of a calculation, see api/promotion-service.yaml CalculationResult.
 */
public record CalculationResult(
        List<CalculatedLine> items,
        long subtotalCents,
        long promotionDiscountCents,
        long couponDiscountCents,
        long discountTotalCents,
        long payableCents,
        String currency,
        AppliedPromotion appliedPromotion,
        AppliedCoupon appliedCoupon) {
}
