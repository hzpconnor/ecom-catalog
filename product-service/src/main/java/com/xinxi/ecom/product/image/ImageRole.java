package com.xinxi.ecom.product.image;

import com.xinxi.ecom.commons.web.ApiException;
import java.util.Arrays;

/**
 * Role of a product image: the main image of the product or a gallery image.
 */
public enum ImageRole {

    MAIN,
    GALLERY;

    public static ImageRole from(String value, String field) {
        if (value == null || value.isBlank()) {
            return GALLERY;
        }
        return Arrays.stream(values())
                .filter(role -> role.name().equals(value))
                .findFirst()
                .orElseThrow(() -> ApiException.badRequest("VALIDATION_ERROR",
                        field + " must be one of " + Arrays.toString(values())));
    }
}
