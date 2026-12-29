package com.xinxi.ecom.promotion.calculation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;

import com.xinxi.ecom.promotion.coupon.CouponDiscount;
import com.xinxi.ecom.promotion.coupon.CouponService;
import com.xinxi.ecom.promotion.promotion.Promotion;
import com.xinxi.ecom.promotion.promotion.PromotionRepository;
import com.xinxi.ecom.promotion.promotion.PromotionScope;
import com.xinxi.ecom.promotion.promotion.PromotionType;
import com.xinxi.ecom.promotion.support.ActiveStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Calculation rules of domain.md section 4.
 */
@ExtendWith(MockitoExtension.class)
class CalculationServiceTest {

    private static final UUID USER_ID = UUID.randomUUID();

    @Mock
    private PromotionRepository promotionRepository;

    @Mock
    private CouponService couponService;

    @InjectMocks
    private CalculationService calculationService;

    @Test
    void noPromotionAppliesBelowTheThreshold() {
        given(promotionRepository.findByStatusAndStartAtLessThanEqualAndEndAtGreaterThanEqual(any(), any(), any()))
                .willReturn(List.of(fullReduction(50000L, 5000L, 10, UUID.randomUUID())));

        CalculationResult result = calculationService.calculate(request(List.of(item(1, 1000L)), null), USER_ID);

        assertThat(result.subtotalCents()).isEqualTo(1000L);
        assertThat(result.promotionDiscountCents()).isZero();
        assertThat(result.appliedPromotion()).isNull();
        assertThat(result.payableCents()).isEqualTo(1000L);
        assertThat(result.items().get(0).lineDiscountCents()).isZero();
    }

    @Test
    void theLargestDiscountWins() {
        Promotion fixed = fullReduction(0L, 5000L, 10, UUID.randomUUID());
        Promotion percent = percentOff(0L, 20, 10, UUID.randomUUID());
        given(promotionRepository.findByStatusAndStartAtLessThanEqualAndEndAtGreaterThanEqual(any(), any(), any()))
                .willReturn(List.of(percent, fixed));

        CalculationResult result = calculationService.calculate(request(List.of(item(1, 10000L)), null), USER_ID);

        assertThat(result.promotionDiscountCents()).isEqualTo(5000L);
        assertThat(result.appliedPromotion().promotionId()).isEqualTo(fixed.getId());
        assertThat(result.appliedPromotion().type()).isEqualTo(PromotionType.FULL_REDUCTION);
    }

    @Test
    void aTieGoesToTheHigherPriority() {
        Promotion low = fullReduction(0L, 1000L, 1, UUID.randomUUID());
        Promotion high = fullReduction(0L, 1000L, 5, UUID.randomUUID());
        given(promotionRepository.findByStatusAndStartAtLessThanEqualAndEndAtGreaterThanEqual(any(), any(), any()))
                .willReturn(List.of(high, low));

        CalculationResult result = calculationService.calculate(request(List.of(item(1, 10000L)), null), USER_ID);

        assertThat(result.appliedPromotion().promotionId()).isEqualTo(high.getId());
    }

    @Test
    void aTieOnDiscountAndPriorityGoesToTheLowerId() {
        UUID first = UUID.fromString("00000000-0000-4000-8000-000000000001");
        UUID second = UUID.fromString("00000000-0000-4000-8000-000000000002");
        given(promotionRepository.findByStatusAndStartAtLessThanEqualAndEndAtGreaterThanEqual(any(), any(), any()))
                .willReturn(List.of(fullReduction(0L, 1000L, 5, second), fullReduction(0L, 1000L, 5, first)));

        CalculationResult result = calculationService.calculate(request(List.of(item(1, 10000L)), null), USER_ID);

        assertThat(result.appliedPromotion().promotionId()).isEqualTo(first);
    }

    @Test
    void percentOffIsFlooredAndHonoursItsThreshold() {
        given(promotionRepository.findByStatusAndStartAtLessThanEqualAndEndAtGreaterThanEqual(any(), any(), any()))
                .willReturn(List.of(percentOff(0L, 10, 0, UUID.randomUUID())));

        CalculationResult result = calculationService.calculate(request(List.of(item(1, 999L)), null), USER_ID);

        assertThat(result.promotionDiscountCents()).isEqualTo(99L);
        assertThat(result.payableCents()).isEqualTo(900L);
    }

    @Test
    void percentOffNeedsTheThresholdWhenItHasOne() {
        given(promotionRepository.findByStatusAndStartAtLessThanEqualAndEndAtGreaterThanEqual(any(), any(), any()))
                .willReturn(List.of(percentOff(5000L, 10, 0, UUID.randomUUID())));

        CalculationResult result = calculationService.calculate(request(List.of(item(1, 4000L)), null), USER_ID);

        assertThat(result.promotionDiscountCents()).isZero();
        assertThat(result.appliedPromotion()).isNull();
    }

    @Test
    void categoryScopeCountsOnlyTheEligibleLinesButDistributesOverEveryLine() {
        UUID category = UUID.randomUUID();
        Promotion promotion = fullReduction(0L, 1000L, 0, UUID.randomUUID());
        promotion.setScopeType(PromotionScope.CATEGORY);
        promotion.setScopeCategoryId(category);
        given(promotionRepository.findByStatusAndStartAtLessThanEqualAndEndAtGreaterThanEqual(any(), any(), any()))
                .willReturn(List.of(promotion));

        CalculationRequest request = new CalculationRequest(List.of(
                new CalculationItem(UUID.randomUUID(), category, 1, 2000L),
                new CalculationItem(UUID.randomUUID(), UUID.randomUUID(), 1, 1000L)), null);
        CalculationResult result = calculationService.calculate(request, USER_ID);

        assertThat(result.subtotalCents()).isEqualTo(3000L);
        assertThat(result.promotionDiscountCents()).isEqualTo(1000L);
        assertThat(result.items()).extracting(CalculatedLine::lineDiscountCents).containsExactly(666L, 334L);
        assertThat(result.items()).extracting(CalculatedLine::linePayableCents).containsExactly(1334L, 666L);
    }

    @Test
    void aCouponStacksOnTopOfThePromotion() {
        given(promotionRepository.findByStatusAndStartAtLessThanEqualAndEndAtGreaterThanEqual(any(), any(), any()))
                .willReturn(List.of(fullReduction(50000L, 5000L, 10, UUID.randomUUID())));
        given(couponService.resolveForCalculation(eq(USER_ID), eq("WELCOME50"), eq(100000L), eq(95000L)))
                .willReturn(new CouponDiscount("WELCOME50", 5000L));

        CalculationResult result = calculationService.calculate(request(List.of(item(1, 100000L)), "WELCOME50"),
                USER_ID);

        assertThat(result.promotionDiscountCents()).isEqualTo(5000L);
        assertThat(result.couponDiscountCents()).isEqualTo(5000L);
        assertThat(result.discountTotalCents()).isEqualTo(10000L);
        assertThat(result.payableCents()).isEqualTo(90000L);
        assertThat(result.appliedCoupon().code()).isEqualTo("WELCOME50");
        assertThat(result.currency()).isEqualTo("CNY");
    }

    @Test
    void theTotalDiscountNeverExceedsTheSubtotal() {
        given(promotionRepository.findByStatusAndStartAtLessThanEqualAndEndAtGreaterThanEqual(any(), any(), any()))
                .willReturn(List.of());
        given(couponService.resolveForCalculation(eq(USER_ID), eq("HUGE"), eq(1000L), eq(1000L)))
                .willReturn(new CouponDiscount("HUGE", 999999L));

        CalculationResult result = calculationService.calculate(request(List.of(item(1, 1000L)), "HUGE"), USER_ID);

        assertThat(result.discountTotalCents()).isEqualTo(1000L);
        assertThat(result.payableCents()).isZero();
        assertThat(result.items().get(0).linePayableCents()).isZero();
    }

    @Test
    void theLastLineAbsorbsTheRoundingRemainder() {
        given(promotionRepository.findByStatusAndStartAtLessThanEqualAndEndAtGreaterThanEqual(any(), any(), any()))
                .willReturn(List.of(fullReduction(0L, 1000L, 0, UUID.randomUUID())));

        CalculationResult result = calculationService.calculate(
                request(List.of(item(1, 1000L), item(1, 1000L), item(1, 1000L)), null), USER_ID);

        assertThat(result.items()).extracting(CalculatedLine::lineDiscountCents).containsExactly(333L, 333L, 334L);
        assertThat(result.items()).extracting(CalculatedLine::linePayableCents).containsExactly(667L, 667L, 666L);
        assertThat(result.items().stream().mapToLong(CalculatedLine::lineDiscountCents).sum())
                .isEqualTo(result.discountTotalCents());
    }

    @Test
    void noLineGoesNegativeWhenTheLastLineCannotTakeTheRemainder() {
        given(promotionRepository.findByStatusAndStartAtLessThanEqualAndEndAtGreaterThanEqual(any(), any(), any()))
                .willReturn(List.of(fullReduction(0L, 2L, 0, UUID.randomUUID())));

        CalculationResult result = calculationService.calculate(
                request(List.of(item(1, 1L), item(1, 1L), item(1, 1L)), null), USER_ID);

        assertThat(result.subtotalCents()).isEqualTo(3L);
        assertThat(result.discountTotalCents()).isEqualTo(2L);
        assertThat(result.items()).extracting(CalculatedLine::lineDiscountCents).containsExactly(0L, 1L, 1L);
        assertThat(result.items()).extracting(CalculatedLine::linePayableCents).containsExactly(1L, 0L, 0L);
    }

    @Test
    void aZeroSubtotalIsHandled() {
        given(promotionRepository.findByStatusAndStartAtLessThanEqualAndEndAtGreaterThanEqual(any(), any(), any()))
                .willReturn(List.of(fullReduction(0L, 500L, 0, UUID.randomUUID())));

        CalculationResult result = calculationService.calculate(request(List.of(item(2, 0L)), null), USER_ID);

        assertThat(result.subtotalCents()).isZero();
        assertThat(result.discountTotalCents()).isZero();
        assertThat(result.payableCents()).isZero();
        assertThat(result.items().get(0).linePayableCents()).isZero();
    }

    private static CalculationRequest request(List<CalculationItem> items, String couponCode) {
        return new CalculationRequest(items, couponCode);
    }

    private static CalculationItem item(int quantity, long unitPriceCents) {
        return new CalculationItem(UUID.randomUUID(), null, quantity, unitPriceCents);
    }

    private static Promotion fullReduction(long thresholdCents, long discountCents, int priority, UUID id) {
        Promotion promotion = promotion(PromotionType.FULL_REDUCTION, thresholdCents, priority, id);
        promotion.setDiscountCents(discountCents);
        return promotion;
    }

    private static Promotion percentOff(long thresholdCents, int discountPercent, int priority, UUID id) {
        Promotion promotion = promotion(PromotionType.PERCENT_OFF, thresholdCents, priority, id);
        promotion.setDiscountPercent(discountPercent);
        return promotion;
    }

    private static Promotion promotion(PromotionType type, long thresholdCents, int priority, UUID id) {
        Promotion promotion = new Promotion();
        promotion.setId(id);
        promotion.setName("promotion " + id);
        promotion.setType(type);
        promotion.setThresholdCents(thresholdCents);
        promotion.setScopeType(PromotionScope.ALL);
        promotion.setPriority(priority);
        promotion.setStatus(ActiveStatus.ACTIVE);
        promotion.setStartAt(Instant.now().minusSeconds(3600));
        promotion.setEndAt(Instant.now().plusSeconds(3600));
        promotion.setCreatedAt(Instant.now());
        promotion.setUpdatedAt(Instant.now());
        return promotion;
    }
}
