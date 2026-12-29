package com.xinxi.ecom.promotion.coupon;

import com.xinxi.ecom.commons.security.CurrentUser;
import com.xinxi.ecom.commons.web.PageResponse;
import com.xinxi.ecom.promotion.support.PageRequests;
import java.util.Set;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The coupons of the authenticated user.
 */
@RestController
@RequestMapping("/api/v1/users/me/coupons")
public class MyCouponController {

    private static final Set<String> SORT_FIELDS = Set.of("code", "status", "claimedAt", "reservedAt", "usedAt");

    private final CouponService couponService;

    public MyCouponController(CouponService couponService) {
        this.couponService = couponService;
    }

    @GetMapping
    public PageResponse<UserCouponDto> listMine(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String status) {
        return couponService.listMine(CurrentUser.requiredUserId(), UserCouponStatus.from(status, "status"),
                PageRequests.of(page, size, sort, SORT_FIELDS, Sort.by(Sort.Direction.DESC, "claimedAt")));
    }
}
