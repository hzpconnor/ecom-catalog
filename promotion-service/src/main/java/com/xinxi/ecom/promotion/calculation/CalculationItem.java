package com.xinxi.ecom.promotion.calculation;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/**
 * One line of a calculation request, see api/promotion-service.yaml CalculationRequest.
 */
public record CalculationItem(
        @NotNull UUID skuId,
        UUID categoryId,
        @NotNull @Min(1) @Max(99) Integer quantity,
        @NotNull @Min(0) Long unitPriceCents) {
}
