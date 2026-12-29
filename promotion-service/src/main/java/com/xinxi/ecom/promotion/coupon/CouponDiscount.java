package com.xinxi.ecom.promotion.coupon;

/**
 * Discount a coupon contributes to a calculation, already capped at the amount that is left after
 * the promotion discount.
 */
public record CouponDiscount(String code, long discountCents) {
}
