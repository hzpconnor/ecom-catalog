package com.xinxi.ecom.promotion.promotion;

import com.xinxi.ecom.promotion.support.ActiveStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PromotionRepository extends JpaRepository<Promotion, UUID> {

    Page<Promotion> findByStatus(ActiveStatus status, Pageable pageable);

    /**
     * Promotions that are ACTIVE and whose window [startAt, endAt] contains the given instant.
     */
    List<Promotion> findByStatusAndStartAtLessThanEqualAndEndAtGreaterThanEqual(ActiveStatus status,
            Instant startAt, Instant endAt);
}
