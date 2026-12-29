package com.xinxi.ecom.promotion.promotion;

import com.xinxi.ecom.promotion.support.ActiveStatus;
import java.time.Instant;
import java.util.UUID;

/**
 * Response of the promotion admin endpoints, see api/promotion-service.yaml PromotionDto.
 */
public record PromotionDto(
        UUID id,
        String name,
        PromotionType type,
        long thresholdCents,
        Long discountCents,
        Integer discountPercent,
        PromotionScope scopeType,
        UUID scopeCategoryId,
        int priority,
        ActiveStatus status,
        Instant startAt,
        Instant endAt,
        Instant createdAt,
        Instant updatedAt) {

    public static PromotionDto from(Promotion promotion) {
        return new PromotionDto(promotion.getId(), promotion.getName(), promotion.getType(),
                promotion.getThresholdCents(), promotion.getDiscountCents(), promotion.getDiscountPercent(),
                promotion.getScopeType(), promotion.getScopeCategoryId(), promotion.getPriority(),
                promotion.getStatus(), promotion.getStartAt(), promotion.getEndAt(),
                promotion.getCreatedAt(), promotion.getUpdatedAt());
    }
}
