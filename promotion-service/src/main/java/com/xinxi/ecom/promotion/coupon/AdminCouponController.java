package com.xinxi.ecom.promotion.coupon;

import com.xinxi.ecom.commons.web.PageResponse;
import com.xinxi.ecom.promotion.support.PageRequests;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Administration listing of the per-user coupons with the filters userId, status and code.
 */
@RestController
@RequestMapping("/api/v1/admin/coupons")
public class AdminCouponController {

    private static final Set<String> SORT_FIELDS = Set.of("code", "status", "claimedAt", "reservedAt", "usedAt");

    private final CouponService couponService;

    public AdminCouponController(CouponService couponService) {
        this.couponService = couponService;
    }

    @GetMapping
    public PageResponse<UserCouponDto> list(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) UUID userId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String code) {
        return couponService.listUserCoupons(userId, UserCouponStatus.from(status, "status"), code,
                PageRequests.of(page, size, sort, SORT_FIELDS, Sort.by(Sort.Direction.DESC, "claimedAt")));
    }
}
