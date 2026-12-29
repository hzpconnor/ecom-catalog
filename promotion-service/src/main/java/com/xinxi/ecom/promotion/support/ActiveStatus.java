package com.xinxi.ecom.promotion.support;

import com.xinxi.ecom.commons.web.ApiException;
import java.util.Arrays;

/**
 * Lifecycle of a promotion and of a coupon template, see domain.md. Query parameters carry the value
 * as a string so that an unknown value is reported as VALIDATION_ERROR instead of a failure.
 */
public enum ActiveStatus {

    ACTIVE,
    INACTIVE;

    /**
     * @return null when no value was given, otherwise the matching constant
     */
    public static ActiveStatus from(String value, String field) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return Arrays.stream(values())
                .filter(status -> status.name().equals(value))
                .findFirst()
                .orElseThrow(() -> ApiException.badRequest("VALIDATION_ERROR",
                        field + " must be one of " + Arrays.toString(values())));
    }
}
