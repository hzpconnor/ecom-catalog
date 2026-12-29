package com.xinxi.ecom.promotion.coupon;

import com.xinxi.ecom.commons.web.ApiException;
import java.util.Arrays;

/**
 * State machine of a per-user coupon (domain.md):
 * AVAILABLE -> RESERVED -> REDEEMED; RESERVED -> RELEASED -> AVAILABLE; AVAILABLE -> EXPIRED.
 * Query parameters carry the value as a string so that an unknown value is reported as
 * VALIDATION_ERROR instead of a failure.
 */
public enum UserCouponStatus {

    AVAILABLE,
    RESERVED,
    REDEEMED,
    RELEASED,
    EXPIRED;

    /**
     * @return null when no value was given, otherwise the matching constant
     */
    public static UserCouponStatus from(String value, String field) {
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
