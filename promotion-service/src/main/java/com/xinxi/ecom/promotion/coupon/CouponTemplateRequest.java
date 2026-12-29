package com.xinxi.ecom.promotion.coupon;

import com.xinxi.ecom.promotion.support.ActiveStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/**
 * Body of the coupon template admin endpoints, see api/promotion-service.yaml CouponTemplateRequest.
 * thresholdCents defaults to 0 and perUserLimit to 1; totalQuantity may be omitted for a template
 * without a total limit.
 */
public record CouponTemplateRequest(
        @NotBlank @Size(max = 32) String code,
        @NotBlank @Size(max = 120) String name,
        @NotNull CouponType type,
        @Min(0) Long thresholdCents,
        @Min(0) Long discountCents,
        @Min(1) @Max(99) Integer discountPercent,
        @Min(1) Integer totalQuantity,
        @Min(1) Integer perUserLimit,
        @NotNull ActiveStatus status,
        @NotNull Instant startAt,
        @NotNull Instant endAt) {
}
