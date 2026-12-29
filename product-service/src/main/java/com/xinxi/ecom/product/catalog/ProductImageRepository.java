package com.xinxi.ecom.product.catalog;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductImageRepository extends JpaRepository<ProductImage, UUID> {

    List<ProductImage> findByProductIdOrderBySortOrderAscCreatedAtAsc(UUID productId);

    List<ProductImage> findByProductIdInOrderBySortOrderAscCreatedAtAsc(List<UUID> productIds);

    List<ProductImage> findByProductIdAndSkuIdOrderBySortOrderAscCreatedAtAsc(UUID productId, UUID skuId);
}
