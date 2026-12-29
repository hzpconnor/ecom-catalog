package com.xinxi.ecom.user;

import com.xinxi.ecom.commons.web.ApiException;
import java.util.UUID;

/**
 * Parses the UUID path parameters of the contract. A malformed identifier is a validation error,
 * not an internal error.
 */
public final class Uuids {

    private Uuids() {
    }

    public static UUID parse(String value, String field) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw ApiException.badRequest("VALIDATION_ERROR", field + " must be a UUID");
        }
    }
}
