package com.xinxi.ecom.promotion.coupon;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;

import com.xinxi.ecom.commons.event.EventTypes;
import com.xinxi.ecom.commons.event.Events;
import com.xinxi.ecom.commons.event.Topics;
import com.xinxi.ecom.commons.outbox.OutboxService;
import com.xinxi.ecom.commons.web.ApiException;
import com.xinxi.ecom.promotion.support.ActiveStatus;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Coupon rules of domain.md: claim, reserve, release, redeem and the calculation lookup.
 */
@ExtendWith(MockitoExtension.class)
class CouponServiceTest {

    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID TEMPLATE_ID = UUID.randomUUID();
    private static final String CODE = "WELCOME50";

    @Mock
    private UserCouponRepository userCouponRepository;

    @Mock
    private CouponTemplateRepository couponTemplateRepository;

    @Mock
    private OutboxService outboxService;

    @InjectMocks
    private CouponService couponService;

    // ---- claim ----

    @Test
    void claimCreatesTheCouponIncrementsTheCounterAndEmitsTheEvent() {
        CouponTemplate template = template(CouponType.FIXED_OFF, 20000L, 5000L, null, 1, 1000);
        given(couponTemplateRepository.findByCode(CODE)).willReturn(Optional.of(template));
        given(couponTemplateRepository.findByIdForUpdate(TEMPLATE_ID)).willReturn(Optional.of(template));
        given(userCouponRepository.countByTemplateIdAndUserId(TEMPLATE_ID, USER_ID)).willReturn(0L);
        given(userCouponRepository.save(any(UserCoupon.class))).willAnswer(invocation -> {
            UserCoupon coupon = invocation.getArgument(0);
            coupon.setId(UUID.randomUUID());
            return coupon;
        });

        UserCouponDto result = couponService.claim(USER_ID, CODE);

        assertThat(result.code()).isEqualTo(CODE);
        assertThat(result.status()).isEqualTo(UserCouponStatus.AVAILABLE);
        assertThat(result.templateId()).isEqualTo(TEMPLATE_ID);
        assertThat(result.userId()).isEqualTo(USER_ID);
        assertThat(result.expiresAt()).isEqualTo(template.getEndAt());
        assertThat(template.getClaimedCount()).isEqualTo(1);

        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        then(outboxService).should().enqueue(eq(Topics.PROMOTION), eq(EventTypes.COUPON_CLAIMED),
                eq(result.id()), payload.capture());
        Events.CouponClaimed event = (Events.CouponClaimed) payload.getValue();
        assertThat(event.templateId()).isEqualTo(TEMPLATE_ID);
        assertThat(event.code()).isEqualTo(CODE);
        assertThat(event.userId()).isEqualTo(USER_ID);
        assertThat(event.claimedAt()).isNotNull();
    }

    @Test
    void claimRejectsASecondClaimOfTheSameTemplate() {
        CouponTemplate template = template(CouponType.FIXED_OFF, 20000L, 5000L, null, 1, 1000);
        given(couponTemplateRepository.findByCode(CODE)).willReturn(Optional.of(template));
        given(couponTemplateRepository.findByIdForUpdate(TEMPLATE_ID)).willReturn(Optional.of(template));
        given(userCouponRepository.countByTemplateIdAndUserId(TEMPLATE_ID, USER_ID)).willReturn(1L);

        assertThatThrownBy(() -> couponService.claim(USER_ID, CODE))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code()).isEqualTo("COUPON_ALREADY_CLAIMED"));
        then(outboxService).shouldHaveNoInteractions();
    }

    @Test
    void claimRejectsAnExhaustedTemplate() {
        CouponTemplate template = template(CouponType.FIXED_OFF, 20000L, 5000L, null, 5, 1);
        template.setClaimedCount(1);
        given(couponTemplateRepository.findByCode(CODE)).willReturn(Optional.of(template));
        given(couponTemplateRepository.findByIdForUpdate(TEMPLATE_ID)).willReturn(Optional.of(template));
        given(userCouponRepository.countByTemplateIdAndUserId(TEMPLATE_ID, USER_ID)).willReturn(0L);

        assertThatThrownBy(() -> couponService.claim(USER_ID, CODE))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code()).isEqualTo("COUPON_LIMIT_REACHED"));
        then(outboxService).shouldHaveNoInteractions();
    }

    @Test
    void claimRejectsAnUnknownCode() {
        given(couponTemplateRepository.findByCode(CODE)).willReturn(Optional.empty());

        assertThatThrownBy(() -> couponService.claim(USER_ID, CODE))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code())
                        .isEqualTo("COUPON_TEMPLATE_NOT_FOUND"));
    }

    @Test
    void claimRejectsAnInactiveTemplate() {
        CouponTemplate template = template(CouponType.FIXED_OFF, 20000L, 5000L, null, 1, 1000);
        template.setStatus(ActiveStatus.INACTIVE);
        given(couponTemplateRepository.findByCode(CODE)).willReturn(Optional.of(template));

        assertThatThrownBy(() -> couponService.claim(USER_ID, CODE))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code()).isEqualTo("COUPON_NOT_CLAIMABLE"));
    }

    @Test
    void claimRejectsATemplateOutsideItsWindow() {
        CouponTemplate template = template(CouponType.FIXED_OFF, 20000L, 5000L, null, 1, 1000);
        template.setStartAt(Instant.now().minusSeconds(7200));
        template.setEndAt(Instant.now().minusSeconds(3600));
        given(couponTemplateRepository.findByCode(CODE)).willReturn(Optional.of(template));

        assertThatThrownBy(() -> couponService.claim(USER_ID, CODE))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code()).isEqualTo("COUPON_NOT_CLAIMABLE"));
    }

    // ---- reserve ----

    @Test
    void reserveStoresTheOrderAndTheReservationTime() {
        UUID orderId = UUID.randomUUID();
        UserCoupon coupon = coupon(UserCouponStatus.AVAILABLE, null);
        given(userCouponRepository.findByUserIdAndCodeOrderByClaimedAtAsc(USER_ID, CODE)).willReturn(List.of(coupon));
        given(couponTemplateRepository.findById(TEMPLATE_ID))
                .willReturn(Optional.of(template(CouponType.FIXED_OFF, 20000L, 5000L, null, 1, 1000)));
        given(userCouponRepository.save(any(UserCoupon.class))).willAnswer(invocation -> invocation.getArgument(0));

        UserCouponDto result = couponService.reserve(USER_ID, CODE, orderId);

        assertThat(result.status()).isEqualTo(UserCouponStatus.RESERVED);
        assertThat(result.orderId()).isEqualTo(orderId);
        assertThat(result.reservedAt()).isNotNull();
        then(outboxService).shouldHaveNoInteractions();
    }

    @Test
    void reserveIsIdempotentForTheSameOrder() {
        UUID orderId = UUID.randomUUID();
        UserCoupon coupon = coupon(UserCouponStatus.RESERVED, orderId);
        given(userCouponRepository.findByUserIdAndCodeOrderByClaimedAtAsc(USER_ID, CODE)).willReturn(List.of(coupon));
        given(couponTemplateRepository.findById(TEMPLATE_ID))
                .willReturn(Optional.of(template(CouponType.FIXED_OFF, 20000L, 5000L, null, 1, 1000)));

        UserCouponDto result = couponService.reserve(USER_ID, CODE, orderId);

        assertThat(result.id()).isEqualTo(coupon.getId());
        assertThat(result.status()).isEqualTo(UserCouponStatus.RESERVED);
        then(userCouponRepository).should(never()).save(any(UserCoupon.class));
        then(outboxService).shouldHaveNoInteractions();
    }

    @Test
    void reserveRejectsACouponReservedForAnotherOrder() {
        UserCoupon coupon = coupon(UserCouponStatus.RESERVED, UUID.randomUUID());
        given(userCouponRepository.findByUserIdAndCodeOrderByClaimedAtAsc(USER_ID, CODE)).willReturn(List.of(coupon));

        assertThatThrownBy(() -> couponService.reserve(USER_ID, CODE, UUID.randomUUID()))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code())
                        .isEqualTo("COUPON_RESERVED_BY_OTHER_ORDER"));
    }

    @Test
    void reserveRejectsACouponThatIsNotAvailable() {
        UserCoupon coupon = coupon(UserCouponStatus.REDEEMED, UUID.randomUUID());
        given(userCouponRepository.findByUserIdAndCodeOrderByClaimedAtAsc(USER_ID, CODE)).willReturn(List.of(coupon));

        assertThatThrownBy(() -> couponService.reserve(USER_ID, CODE, UUID.randomUUID()))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code()).isEqualTo("COUPON_NOT_APPLICABLE"));
    }

    @Test
    void reserveRejectsACouponTheCallerDoesNotOwn() {
        given(userCouponRepository.findByUserIdAndCodeOrderByClaimedAtAsc(USER_ID, CODE)).willReturn(List.of());

        assertThatThrownBy(() -> couponService.reserve(USER_ID, CODE, UUID.randomUUID()))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code()).isEqualTo("COUPON_NOT_FOUND"));
    }

    // ---- release ----

    @Test
    void releaseEmitsTheEventAndMakesTheCouponAvailableAgain() {
        UUID orderId = UUID.randomUUID();
        UserCoupon coupon = coupon(UserCouponStatus.RESERVED, orderId);
        given(userCouponRepository.findByUserIdAndCodeOrderByClaimedAtAsc(USER_ID, CODE)).willReturn(List.of(coupon));

        couponService.release(USER_ID, CODE, orderId);

        assertThat(coupon.getStatus()).isEqualTo(UserCouponStatus.AVAILABLE);
        assertThat(coupon.getOrderId()).isNull();
        assertThat(coupon.getReservedAt()).isNull();
        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        then(outboxService).should().enqueue(eq(Topics.PROMOTION), eq(EventTypes.COUPON_RELEASED),
                eq(coupon.getId()), payload.capture());
        assertThat(((Events.CouponReleased) payload.getValue()).orderId()).isEqualTo(orderId);
    }

    @Test
    void releaseIsANoOpForAnotherOrder() {
        UserCoupon coupon = coupon(UserCouponStatus.RESERVED, UUID.randomUUID());
        given(userCouponRepository.findByUserIdAndCodeOrderByClaimedAtAsc(USER_ID, CODE)).willReturn(List.of(coupon));

        couponService.release(USER_ID, CODE, UUID.randomUUID());

        assertThat(coupon.getStatus()).isEqualTo(UserCouponStatus.RESERVED);
        then(userCouponRepository).should(never()).save(any(UserCoupon.class));
        then(outboxService).shouldHaveNoInteractions();
    }

    @Test
    void theTimerReleasesStaleReservations() {
        UserCoupon coupon = coupon(UserCouponStatus.RESERVED, UUID.randomUUID());
        given(userCouponRepository.findByStatusAndReservedAtBefore(eq(UserCouponStatus.RESERVED), any(Instant.class)))
                .willReturn(List.of(coupon));

        int released = couponService.releaseStaleReservations(Instant.now());

        assertThat(released).isEqualTo(1);
        assertThat(coupon.getStatus()).isEqualTo(UserCouponStatus.AVAILABLE);
        then(outboxService).should().enqueue(eq(Topics.PROMOTION), eq(EventTypes.COUPON_RELEASED),
                eq(coupon.getId()), any());
    }

    // ---- order events ----

    @Test
    void redeemMarksTheReservedCouponAndEmitsTheEvent() {
        UUID orderId = UUID.randomUUID();
        UserCoupon coupon = coupon(UserCouponStatus.RESERVED, orderId);
        given(userCouponRepository.findByOrderIdAndStatus(orderId, UserCouponStatus.RESERVED))
                .willReturn(List.of(coupon));

        int redeemed = couponService.redeemReservedForOrder(orderId);

        assertThat(redeemed).isEqualTo(1);
        assertThat(coupon.getStatus()).isEqualTo(UserCouponStatus.REDEEMED);
        assertThat(coupon.getUsedAt()).isNotNull();
        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        then(outboxService).should().enqueue(eq(Topics.PROMOTION), eq(EventTypes.COUPON_REDEEMED),
                eq(coupon.getId()), payload.capture());
        assertThat(((Events.CouponRedeemed) payload.getValue()).orderId()).isEqualTo(orderId);
    }

    @Test
    void redeemIgnoresAnOrderWithoutReservedCoupons() {
        UUID orderId = UUID.randomUUID();
        given(userCouponRepository.findByOrderIdAndStatus(orderId, UserCouponStatus.RESERVED)).willReturn(List.of());

        assertThat(couponService.redeemReservedForOrder(orderId)).isZero();
        then(outboxService).shouldHaveNoInteractions();
    }

    // ---- calculation lookup ----

    @Test
    void theCalculationUsesTheFixedDiscount() {
        given(userCouponRepository.findByUserIdAndCodeOrderByClaimedAtAsc(USER_ID, CODE))
                .willReturn(List.of(coupon(UserCouponStatus.AVAILABLE, null)));
        given(couponTemplateRepository.findById(TEMPLATE_ID))
                .willReturn(Optional.of(template(CouponType.FIXED_OFF, 20000L, 5000L, null, 1, 1000)));

        CouponDiscount discount = couponService.resolveForCalculation(USER_ID, CODE, 100000L, 95000L);

        assertThat(discount.code()).isEqualTo(CODE);
        assertThat(discount.discountCents()).isEqualTo(5000L);
    }

    @Test
    void theCalculationAppliesPercentOffOnTheRemainingAmount() {
        given(userCouponRepository.findByUserIdAndCodeOrderByClaimedAtAsc(USER_ID, CODE))
                .willReturn(List.of(coupon(UserCouponStatus.AVAILABLE, null)));
        given(couponTemplateRepository.findById(TEMPLATE_ID))
                .willReturn(Optional.of(template(CouponType.PERCENT_OFF, 0L, null, 10, 1, 1000)));

        CouponDiscount discount = couponService.resolveForCalculation(USER_ID, CODE, 100000L, 95000L);

        assertThat(discount.discountCents()).isEqualTo(9500L);
    }

    @Test
    void theCalculationCapsTheDiscountAtTheRemainingAmount() {
        given(userCouponRepository.findByUserIdAndCodeOrderByClaimedAtAsc(USER_ID, CODE))
                .willReturn(List.of(coupon(UserCouponStatus.AVAILABLE, null)));
        given(couponTemplateRepository.findById(TEMPLATE_ID))
                .willReturn(Optional.of(template(CouponType.FIXED_OFF, 0L, 50000L, null, 1, 1000)));

        CouponDiscount discount = couponService.resolveForCalculation(USER_ID, CODE, 1000L, 900L);

        assertThat(discount.discountCents()).isEqualTo(900L);
    }

    @Test
    void theCalculationRejectsACouponTheCallerDoesNotOwn() {
        given(userCouponRepository.findByUserIdAndCodeOrderByClaimedAtAsc(USER_ID, CODE)).willReturn(List.of());

        assertThatThrownBy(() -> couponService.resolveForCalculation(USER_ID, CODE, 100000L, 100000L))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code()).isEqualTo("COUPON_NOT_FOUND"));
    }

    @Test
    void theCalculationRejectsACouponThatIsNotAvailable() {
        given(userCouponRepository.findByUserIdAndCodeOrderByClaimedAtAsc(USER_ID, CODE))
                .willReturn(List.of(coupon(UserCouponStatus.RESERVED, UUID.randomUUID())));

        assertThatThrownBy(() -> couponService.resolveForCalculation(USER_ID, CODE, 100000L, 100000L))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code()).isEqualTo("COUPON_NOT_APPLICABLE"));
    }

    @Test
    void theCalculationRejectsASubtotalBelowTheThreshold() {
        given(userCouponRepository.findByUserIdAndCodeOrderByClaimedAtAsc(USER_ID, CODE))
                .willReturn(List.of(coupon(UserCouponStatus.AVAILABLE, null)));
        given(couponTemplateRepository.findById(TEMPLATE_ID))
                .willReturn(Optional.of(template(CouponType.FIXED_OFF, 20000L, 5000L, null, 1, 1000)));

        assertThatThrownBy(() -> couponService.resolveForCalculation(USER_ID, CODE, 1000L, 1000L))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code()).isEqualTo("COUPON_NOT_APPLICABLE"));
    }

    @Test
    void theCalculationRejectsAnExpiredCoupon() {
        CouponTemplate template = template(CouponType.FIXED_OFF, 20000L, 5000L, null, 1, 1000);
        template.setStartAt(Instant.now().minusSeconds(7200));
        template.setEndAt(Instant.now().minusSeconds(3600));
        given(userCouponRepository.findByUserIdAndCodeOrderByClaimedAtAsc(USER_ID, CODE))
                .willReturn(List.of(coupon(UserCouponStatus.AVAILABLE, null)));
        given(couponTemplateRepository.findById(TEMPLATE_ID)).willReturn(Optional.of(template));

        assertThatThrownBy(() -> couponService.resolveForCalculation(USER_ID, CODE, 100000L, 100000L))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code()).isEqualTo("COUPON_EXPIRED"));
    }

    private static CouponTemplate template(CouponType type, long thresholdCents, Long discountCents,
            Integer discountPercent, int perUserLimit, Integer totalQuantity) {
        CouponTemplate template = new CouponTemplate();
        template.setId(TEMPLATE_ID);
        template.setCode(CODE);
        template.setName("Welcome coupon");
        template.setType(type);
        template.setThresholdCents(thresholdCents);
        template.setDiscountCents(discountCents);
        template.setDiscountPercent(discountPercent);
        template.setTotalQuantity(totalQuantity);
        template.setClaimedCount(0);
        template.setPerUserLimit(perUserLimit);
        template.setStatus(ActiveStatus.ACTIVE);
        template.setStartAt(Instant.now().minusSeconds(3600));
        template.setEndAt(Instant.now().plusSeconds(3600));
        template.setCreatedAt(Instant.now());
        template.setUpdatedAt(Instant.now());
        return template;
    }

    private static UserCoupon coupon(UserCouponStatus status, UUID orderId) {
        UserCoupon coupon = new UserCoupon();
        coupon.setId(UUID.randomUUID());
        coupon.setTemplateId(TEMPLATE_ID);
        coupon.setCode(CODE);
        coupon.setUserId(USER_ID);
        coupon.setStatus(status);
        coupon.setOrderId(orderId);
        coupon.setClaimedAt(Instant.now().minusSeconds(600));
        if (status == UserCouponStatus.RESERVED) {
            coupon.setReservedAt(Instant.now().minusSeconds(300));
        }
        return coupon;
    }
}
