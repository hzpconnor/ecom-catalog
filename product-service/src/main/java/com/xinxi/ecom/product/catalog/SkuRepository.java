package com.xinxi.ecom.product.catalog;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SkuRepository extends JpaRepository<Sku, UUID> {

    List<Sku> findByProductIdOrderByCreatedAtAscSkuCodeAsc(UUID productId);

    List<Sku> findByProductIdInOrderByCreatedAtAscSkuCodeAsc(List<UUID> productIds);

    boolean existsBySkuCode(String skuCode);

    long countByProductIdAndStatus(UUID productId, SkuStatus status);
}
