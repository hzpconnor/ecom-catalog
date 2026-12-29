package com.xinxi.ecom.promotion.coupon;

import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Timer of domain.md: releases coupon reservations that are older than 30 minutes. Scheduling is
 * enabled by the ecom-commons outbox auto configuration.
 */
@Component
public class CouponReservationScheduler {

    private static final Logger log = LoggerFactory.getLogger(CouponReservationScheduler.class);

    private final CouponService couponService;
    private final long timeoutMinutes;

    public CouponReservationScheduler(CouponService couponService,
            @Value("${ecom.promotion.reservation-timeout-minutes:30}") long timeoutMinutes) {
        this.couponService = couponService;
        this.timeoutMinutes = timeoutMinutes;
    }

    @Scheduled(fixedDelayString = "${ecom.promotion.release-interval-ms:60000}")
    public void releaseStaleReservations() {
        Instant cutoff = Instant.now().minus(Duration.ofMinutes(timeoutMinutes));
        int released = couponService.releaseStaleReservations(cutoff);
        if (released > 0) {
            log.info("Released {} coupon reservation(s) older than {} minutes", released, timeoutMinutes);
        }
    }
}
