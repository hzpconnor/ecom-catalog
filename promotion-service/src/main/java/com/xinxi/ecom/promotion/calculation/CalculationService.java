package com.xinxi.ecom.promotion.calculation;

import com.xinxi.ecom.promotion.coupon.CouponDiscount;
import com.xinxi.ecom.promotion.coupon.CouponService;
import com.xinxi.ecom.promotion.promotion.Promotion;
import com.xinxi.ecom.promotion.promotion.PromotionRepository;
import com.xinxi.ecom.promotion.promotion.PromotionScope;
import com.xinxi.ecom.promotion.promotion.PromotionType;
import com.xinxi.ecom.promotion.support.ActiveStatus;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Authoritative discount calculation (domain.md section 4):
 *
 * <ul>
 *   <li>at most one promotion applies, the ACTIVE one inside [startAt, endAt] with the largest
 *       discount; ties go to the higher priority and then to the lower id;</li>
 *   <li>a coupon stacks on top of the promotion;</li>
 *   <li>the total discount never exceeds the subtotal;</li>
 *   <li>line discounts are proportional to the line totals, each floored, and the last line absorbs
 *       the rounding remainder.</li>
 * </ul>
 */
@Service
public class CalculationService {

    private static final String CURRENCY = "CNY";

    private final PromotionRepository promotionRepository;
    private final CouponService couponService;

    public CalculationService(PromotionRepository promotionRepository, CouponService couponService) {
        this.promotionRepository = promotionRepository;
        this.couponService = couponService;
    }

    @Transactional(readOnly = true)
    public CalculationResult calculate(CalculationRequest request, UUID userId) {
        List<Line> lines = request.items().stream().map(Line::of).toList();
        long subtotal = lines.stream().mapToLong(Line::total).sum();

        AppliedPromotion appliedPromotion = bestPromotion(lines, Instant.now());
        long promotionDiscount = appliedPromotion == null ? 0L : appliedPromotion.discountCents();
        long remaining = Math.max(subtotal - promotionDiscount, 0L);

        AppliedCoupon appliedCoupon = null;
        long couponDiscount = 0L;
        String couponCode = request.couponCode();
        if (couponCode != null && !couponCode.isBlank()) {
            CouponDiscount discount = couponService.resolveForCalculation(userId, couponCode.trim(), subtotal,
                    remaining);
            couponDiscount = Math.min(Math.max(discount.discountCents(), 0L), remaining);
            appliedCoupon = new AppliedCoupon(discount.code(), couponDiscount);
        }
        // The promotion discount is capped at the eligible subtotal and the coupon discount at what is
        // left after it, so the total can never exceed the subtotal.
        long discountTotal = promotionDiscount + couponDiscount;

        return new CalculationResult(distribute(lines, subtotal, discountTotal), subtotal, promotionDiscount,
                couponDiscount, discountTotal, subtotal - discountTotal, CURRENCY, appliedPromotion, appliedCoupon);
    }

    private AppliedPromotion bestPromotion(List<Line> lines, Instant now) {
        List<Promotion> candidates = promotionRepository
                .findByStatusAndStartAtLessThanEqualAndEndAtGreaterThanEqual(ActiveStatus.ACTIVE, now, now);
        Promotion best = null;
        long bestDiscount = 0L;
        for (Promotion promotion : candidates) {
            long discount = discountOf(promotion, eligibleSubtotal(promotion, lines));
            if (discount <= 0L) {
                continue;
            }
            if (best == null || isBetter(promotion, discount, best, bestDiscount)) {
                best = promotion;
                bestDiscount = discount;
            }
        }
        if (best == null) {
            return null;
        }
        return new AppliedPromotion(best.getId(), best.getName(), best.getType(), bestDiscount);
    }

    private static boolean isBetter(Promotion candidate, long candidateDiscount, Promotion current,
            long currentDiscount) {
        if (candidateDiscount != currentDiscount) {
            return candidateDiscount > currentDiscount;
        }
        if (candidate.getPriority() != current.getPriority()) {
            return candidate.getPriority() > current.getPriority();
        }
        return candidate.getId().compareTo(current.getId()) < 0;
    }

    private static long eligibleSubtotal(Promotion promotion, List<Line> lines) {
        if (promotion.getScopeType() != PromotionScope.CATEGORY) {
            return lines.stream().mapToLong(Line::total).sum();
        }
        UUID categoryId = promotion.getScopeCategoryId();
        if (categoryId == null) {
            return 0L;
        }
        return lines.stream()
                .filter(line -> categoryId.equals(line.categoryId()))
                .mapToLong(Line::total)
                .sum();
    }

    private static long discountOf(Promotion promotion, long eligible) {
        long threshold = promotion.getThresholdCents();
        long discount;
        if (promotion.getType() == PromotionType.FULL_REDUCTION) {
            if (eligible < threshold) {
                return 0L;
            }
            discount = promotion.getDiscountCents() == null ? 0L : promotion.getDiscountCents();
        } else {
            if (threshold > 0L && eligible < threshold) {
                return 0L;
            }
            long percent = promotion.getDiscountPercent() == null ? 0L : promotion.getDiscountPercent();
            discount = eligible * percent / 100L;
        }
        return Math.min(Math.max(discount, 0L), eligible);
    }

    private static List<CalculatedLine> distribute(List<Line> lines, long subtotal, long discountTotal) {
        int count = lines.size();
        long[] discounts = new long[count];
        if (subtotal > 0L && discountTotal > 0L) {
            long assigned = 0L;
            for (int i = 0; i < count; i++) {
                long lineTotal = lines.get(i).total();
                discounts[i] = Math.min(lineTotal, discountTotal * lineTotal / subtotal);
                assigned += discounts[i];
            }
            // The last line absorbs the rounding remainder. A line that cannot take all of it passes
            // the rest to the previous line, so that the sum stays exact and no line goes negative.
            long remainder = discountTotal - assigned;
            for (int i = count - 1; i >= 0 && remainder > 0L; i--) {
                long share = Math.min(lines.get(i).total() - discounts[i], remainder);
                discounts[i] += share;
                remainder -= share;
            }
        }
        List<CalculatedLine> calculated = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Line line = lines.get(i);
            calculated.add(new CalculatedLine(line.skuId(), line.quantity(), line.unitPriceCents(), line.total(),
                    discounts[i], line.total() - discounts[i]));
        }
        return calculated;
    }

    private record Line(UUID skuId, UUID categoryId, int quantity, long unitPriceCents, long total) {

        static Line of(CalculationItem item) {
            long total = item.unitPriceCents() * item.quantity();
            return new Line(item.skuId(), item.categoryId(), item.quantity(), item.unitPriceCents(), total);
        }
    }
}
