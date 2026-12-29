package com.xinxi.ecom.pricing.price;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SkuPriceRepository extends JpaRepository<SkuPrice, UUID> {
}
