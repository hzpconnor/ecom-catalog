package com.xinxi.ecom.product.catalog;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CategoryRepository extends JpaRepository<Category, UUID> {

    List<Category> findByStatusOrderBySortOrderAscNameAsc(CategoryStatus status);

    List<Category> findByParentId(UUID parentId);

    Optional<Category> findBySlug(String slug);
}
