package com.xinxi.ecom.product.catalog;

import com.xinxi.ecom.commons.web.ApiException;
import java.util.Arrays;

/**
 * Lifecycle of a category, see domain.md. Requests carry the value as a string so that an unknown
 * value is reported as VALIDATION_ERROR instead of a deserialization failure.
 */
public enum CategoryStatus {

    ACTIVE,
    HIDDEN;

    public static CategoryStatus from(String value, String field) {
        if (value == null || value.isBlank()) {
            return ACTIVE;
        }
        return Arrays.stream(values())
                .filter(status -> status.name().equals(value))
                .findFirst()
                .orElseThrow(() -> ApiException.badRequest("VALIDATION_ERROR",
                        field + " must be one of " + Arrays.toString(values())));
    }
}
