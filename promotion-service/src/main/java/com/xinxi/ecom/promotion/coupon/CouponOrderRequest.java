package com.xinxi.ecom.promotion.coupon;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * Body of {@code POST /api/v1/promotions/coupons/reserve} and {@code .../release}, see
 * api/promotion-service.yaml CouponOrderRequest.
 */
public record CouponOrderRequest(@NotBlank @Size(max = 32) String code, @NotNull UUID orderId) {
}
