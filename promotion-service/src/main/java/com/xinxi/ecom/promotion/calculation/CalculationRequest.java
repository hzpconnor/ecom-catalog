package com.xinxi.ecom.promotion.calculation;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Body of {@code POST /api/v1/promotions/calculate}, see api/promotion-service.yaml
 * CalculationRequest.
 */
public record CalculationRequest(
        @NotEmpty @Size(max = 200) @Valid List<CalculationItem> items,
        String couponCode) {
}
