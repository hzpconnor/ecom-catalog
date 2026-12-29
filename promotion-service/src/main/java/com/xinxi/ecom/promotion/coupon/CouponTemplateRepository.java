package com.xinxi.ecom.promotion.coupon;

import com.xinxi.ecom.promotion.support.ActiveStatus;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CouponTemplateRepository extends JpaRepository<CouponTemplate, UUID> {

    Optional<CouponTemplate> findByCode(String code);

    boolean existsByCode(String code);

    Page<CouponTemplate> findByStatus(ActiveStatus status, Pageable pageable);

    /**
     * Row lock used while claiming, so that the quantity check and the increment of claimedCount
     * cannot interleave with another claim.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from CouponTemplate t where t.id = :id")
    Optional<CouponTemplate> findByIdForUpdate(@Param("id") UUID id);
}
