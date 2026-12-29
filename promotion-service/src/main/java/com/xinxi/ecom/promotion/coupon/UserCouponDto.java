package com.xinxi.ecom.promotion.coupon;

import java.time.Instant;
import java.util.UUID;

/**
 * A coupon owned by a user together with the fields of its template, see
 * api/promotion-service.yaml UserCouponDto. expiresAt is the end of the template window.
 */
public record UserCouponDto(
        UUID id,
        UUID templateId,
        String code,
        String name,
        CouponType type,
        long thresholdCents,
        Long discountCents,
        Integer discountPercent,
        UUID userId,
        UserCouponStatus status,
        UUID orderId,
        Instant claimedAt,
        Instant reservedAt,
        Instant usedAt,
        Instant expiresAt) {

    public static UserCouponDto of(UserCoupon coupon, CouponTemplate template) {
        return new UserCouponDto(coupon.getId(), coupon.getTemplateId(), coupon.getCode(), template.getName(),
                template.getType(), template.getThresholdCents(), template.getDiscountCents(),
                template.getDiscountPercent(), coupon.getUserId(), coupon.getStatus(), coupon.getOrderId(),
                coupon.getClaimedAt(), coupon.getReservedAt(), coupon.getUsedAt(), template.getEndAt());
    }
}
