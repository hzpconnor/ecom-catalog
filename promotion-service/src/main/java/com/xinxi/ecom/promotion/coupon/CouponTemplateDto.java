package com.xinxi.ecom.promotion.coupon;

import com.xinxi.ecom.promotion.support.ActiveStatus;
import java.time.Instant;
import java.util.UUID;

/**
 * Response of the coupon template admin endpoints, see api/promotion-service.yaml CouponTemplateDto.
 */
public record CouponTemplateDto(
        UUID id,
        String code,
        String name,
        CouponType type,
        long thresholdCents,
        Long discountCents,
        Integer discountPercent,
        Integer totalQuantity,
        int claimedCount,
        int perUserLimit,
        ActiveStatus status,
        Instant startAt,
        Instant endAt,
        Instant createdAt,
        Instant updatedAt) {

    public static CouponTemplateDto from(CouponTemplate template) {
        return new CouponTemplateDto(template.getId(), template.getCode(), template.getName(), template.getType(),
                template.getThresholdCents(), template.getDiscountCents(), template.getDiscountPercent(),
                template.getTotalQuantity(), template.getClaimedCount(), template.getPerUserLimit(),
                template.getStatus(), template.getStartAt(), template.getEndAt(),
                template.getCreatedAt(), template.getUpdatedAt());
    }
}
