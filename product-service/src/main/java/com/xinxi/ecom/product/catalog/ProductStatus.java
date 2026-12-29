package com.xinxi.ecom.product.catalog;

import com.xinxi.ecom.commons.web.ApiException;
import java.util.Arrays;

/**
 * Lifecycle of a product, see domain.md.
 */
public enum ProductStatus {

    DRAFT,
    ACTIVE,
    OFFLINE;

    public static ProductStatus from(String value, String field) {
        if (value == null || value.isBlank()) {
            throw ApiException.badRequest("VALIDATION_ERROR", field + " is required");
        }
        return Arrays.stream(values())
                .filter(status -> status.name().equals(value))
                .findFirst()
                .orElseThrow(() -> ApiException.badRequest("VALIDATION_ERROR",
                        field + " must be one of " + Arrays.toString(values())));
    }
}
