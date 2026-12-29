package com.xinxi.ecom.product.catalog;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * Body of the category create and update endpoints, see api/product-service.yaml CategoryRequest.
 */
public record CategoryRequest(
        @NotBlank @Size(max = 64) String name,
        @NotBlank @Size(max = 64) @Pattern(regexp = "^[a-z0-9-]+$") String slug,
        UUID parentId,
        Integer sortOrder,
        String status) {
}
