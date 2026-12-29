package com.xinxi.ecom.promotion.coupon;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/v1/promotions/coupons/claim}.
 */
public record ClaimCouponRequest(@NotBlank @Size(max = 32) String code) {
}
