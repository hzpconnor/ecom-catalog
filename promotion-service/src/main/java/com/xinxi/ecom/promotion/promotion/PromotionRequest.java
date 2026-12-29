package com.xinxi.ecom.promotion.promotion;

import com.xinxi.ecom.promotion.support.ActiveStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

/**
 * Body of the promotion admin endpoints, see api/promotion-service.yaml PromotionRequest.
 * thresholdCents defaults to 0, scopeType to ALL and priority to 0.
 */
public record PromotionRequest(
        @NotBlank @Size(max = 120) String name,
        @NotNull PromotionType type,
        @Min(0) Long thresholdCents,
        @Min(0) Long discountCents,
        @Min(1) @Max(99) Integer discountPercent,
        PromotionScope scopeType,
        UUID scopeCategoryId,
        Integer priority,
        @NotNull ActiveStatus status,
        @NotNull Instant startAt,
        @NotNull Instant endAt) {
}
