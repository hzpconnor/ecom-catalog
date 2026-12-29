package com.xinxi.ecom.promotion.calculation;

import com.xinxi.ecom.promotion.promotion.PromotionType;
import java.util.UUID;

/**
 * The promotion that was applied, see api/promotion-service.yaml CalculationResult.
 */
public record AppliedPromotion(UUID promotionId, String name, PromotionType type, long discountCents) {
}
