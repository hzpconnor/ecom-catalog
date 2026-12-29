package com.xinxi.ecom.promotion.coupon;

import com.xinxi.ecom.commons.security.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Claim, reserve and release of the caller's coupons; the security configuration requires a token
 * for everything under /api/v1.
 */
@RestController
@RequestMapping("/api/v1/promotions/coupons")
public class CouponController {

    private final CouponService couponService;

    public CouponController(CouponService couponService) {
        this.couponService = couponService;
    }

    @PostMapping("/claim")
    @ResponseStatus(HttpStatus.CREATED)
    public UserCouponDto claim(@Valid @RequestBody ClaimCouponRequest request) {
        return couponService.claim(CurrentUser.requiredUserId(), request.code());
    }

    @PostMapping("/reserve")
    public UserCouponDto reserve(@Valid @RequestBody CouponOrderRequest request) {
        return couponService.reserve(CurrentUser.requiredUserId(), request.code(), request.orderId());
    }

    @PostMapping("/release")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void release(@Valid @RequestBody CouponOrderRequest request) {
        couponService.release(CurrentUser.requiredUserId(), request.code(), request.orderId());
    }
}
