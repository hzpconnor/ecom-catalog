package com.xinxi.ecom.product.catalog;

import java.time.Instant;
import java.util.UUID;

/**
 * Category as returned by the admin endpoints, see api/product-service.yaml CategoryDto.
 */
public record CategoryDto(
        UUID id,
        UUID parentId,
        String name,
        String slug,
        int sortOrder,
        String status,
        Instant createdAt,
        Instant updatedAt) {

    public static CategoryDto from(Category category) {
        return new CategoryDto(category.getId(), category.getParentId(), category.getName(), category.getSlug(),
                category.getSortOrder(), category.getStatus().name(), category.getCreatedAt(),
                category.getUpdatedAt());
    }
}
