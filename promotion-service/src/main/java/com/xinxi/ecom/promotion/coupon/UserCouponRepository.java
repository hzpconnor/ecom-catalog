package com.xinxi.ecom.promotion.coupon;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface UserCouponRepository extends JpaRepository<UserCoupon, UUID>, JpaSpecificationExecutor<UserCoupon> {

    List<UserCoupon> findByUserIdAndCodeOrderByClaimedAtAsc(UUID userId, String code);

    long countByTemplateIdAndUserId(UUID templateId, UUID userId);

    Page<UserCoupon> findByUserId(UUID userId, Pageable pageable);

    Page<UserCoupon> findByUserIdAndStatus(UUID userId, UserCouponStatus status, Pageable pageable);

    List<UserCoupon> findByOrderIdAndStatus(UUID orderId, UserCouponStatus status);

    List<UserCoupon> findByStatusAndReservedAtBefore(UserCouponStatus status, Instant cutoff);
}
