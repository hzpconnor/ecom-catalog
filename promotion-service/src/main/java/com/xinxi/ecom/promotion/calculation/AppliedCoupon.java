package com.xinxi.ecom.promotion.calculation;

/**
 * The coupon that was applied, see api/promotion-service.yaml CalculationResult.
 */
public record AppliedCoupon(String code, long discountCents) {
}
