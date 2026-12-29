package com.xinxi.ecom.promotion.coupon;

import com.xinxi.ecom.commons.event.EventTypes;
import com.xinxi.ecom.commons.event.Events;
import com.xinxi.ecom.commons.event.Topics;
import com.xinxi.ecom.commons.outbox.OutboxService;
import com.xinxi.ecom.commons.web.ApiException;
import com.xinxi.ecom.commons.web.PageResponse;
import com.xinxi.ecom.promotion.support.ActiveStatus;
import com.xinxi.ecom.promotion.support.Timestamps;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Per-user coupons: claim, reserve, release, redeem and the lookup used by the calculation.
 *
 * <p>Release is implemented as RESERVED -> RELEASED (with the {@code coupon.released} event) followed
 * by RELEASED -> AVAILABLE inside the same transaction, so a released coupon can be used again and
 * the RELEASED state is never visible outside the transaction.
 */
@Service
public class CouponService {

    private final UserCouponRepository userCouponRepository;
    private final CouponTemplateRepository couponTemplateRepository;
    private final OutboxService outboxService;

    public CouponService(UserCouponRepository userCouponRepository,
            CouponTemplateRepository couponTemplateRepository, OutboxService outboxService) {
        this.userCouponRepository = userCouponRepository;
        this.couponTemplateRepository = couponTemplateRepository;
        this.outboxService = outboxService;
    }

    /**
     * Claims one coupon of a template for a user: increments claimedCount and emits coupon.claimed.
     */
    @Transactional
    public UserCouponDto claim(UUID userId, String code) {
        String normalized = normalize(code);
        CouponTemplate found = couponTemplateRepository.findByCode(normalized)
                .orElseThrow(() -> templateNotFound(normalized));
        Instant now = Timestamps.now();
        if (found.getStatus() != ActiveStatus.ACTIVE) {
            throw ApiException.conflict("COUPON_NOT_CLAIMABLE", "Coupon " + normalized + " is not active");
        }
        if (now.isBefore(found.getStartAt()) || now.isAfter(found.getEndAt())) {
            throw ApiException.conflict("COUPON_NOT_CLAIMABLE",
                    "Coupon " + normalized + " is outside its claim window");
        }
        // The row lock makes the quantity check and the increment atomic.
        CouponTemplate template = couponTemplateRepository.findByIdForUpdate(found.getId())
                .orElseThrow(() -> templateNotFound(normalized));
        if (userCouponRepository.countByTemplateIdAndUserId(template.getId(), userId) >= template.getPerUserLimit()) {
            throw ApiException.conflict("COUPON_ALREADY_CLAIMED",
                    "Coupon " + normalized + " was already claimed by this user");
        }
        if (template.getTotalQuantity() != null && template.getClaimedCount() >= template.getTotalQuantity()) {
            throw ApiException.conflict("COUPON_LIMIT_REACHED", "Coupon " + normalized + " is fully claimed");
        }
        template.setClaimedCount(template.getClaimedCount() + 1);
        template.setUpdatedAt(now);
        couponTemplateRepository.save(template);

        UserCoupon coupon = new UserCoupon();
        coupon.setTemplateId(template.getId());
        coupon.setCode(template.getCode());
        coupon.setUserId(userId);
        coupon.setStatus(UserCouponStatus.AVAILABLE);
        coupon.setClaimedAt(now);
        UserCoupon saved = userCouponRepository.save(coupon);

        outboxService.enqueue(Topics.PROMOTION, EventTypes.COUPON_CLAIMED, saved.getId(),
                new Events.CouponClaimed(saved.getId(), template.getId(), template.getCode(), userId, now));
        return UserCouponDto.of(saved, template);
    }

    @Transactional(readOnly = true)
    public PageResponse<UserCouponDto> listMine(UUID userId, UserCouponStatus status, Pageable pageable) {
        Page<UserCoupon> page = status == null
                ? userCouponRepository.findByUserId(userId, pageable)
                : userCouponRepository.findByUserIdAndStatus(userId, status, pageable);
        return toPage(page);
    }

    /**
     * Administration listing with the optional filters userId, status and code.
     */
    @Transactional(readOnly = true)
    public PageResponse<UserCouponDto> listUserCoupons(UUID userId, UserCouponStatus status, String code,
            Pageable pageable) {
        Specification<UserCoupon> specification = (root, query, builder) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (userId != null) {
                predicates.add(builder.equal(root.get("userId"), userId));
            }
            if (status != null) {
                predicates.add(builder.equal(root.get("status"), status));
            }
            if (code != null && !code.isBlank()) {
                predicates.add(builder.equal(root.get("code"), normalize(code)));
            }
            return builder.and(predicates.toArray(new Predicate[0]));
        };
        return toPage(userCouponRepository.findAll(specification, pageable));
    }

    /**
     * Reserves one of the caller's coupons for an order. Idempotent on code plus orderId: a coupon
     * that is already reserved for that order is returned unchanged.
     */
    @Transactional
    public UserCouponDto reserve(UUID userId, String code, UUID orderId) {
        List<UserCoupon> owned = ownedCoupons(userId, code);
        for (UserCoupon coupon : owned) {
            if (coupon.getStatus() == UserCouponStatus.RESERVED && orderId.equals(coupon.getOrderId())) {
                return toDto(coupon);
            }
        }
        UserCoupon available = owned.stream()
                .filter(coupon -> coupon.getStatus() == UserCouponStatus.AVAILABLE)
                .findFirst()
                .orElse(null);
        if (available == null) {
            boolean reservedElsewhere = owned.stream()
                    .anyMatch(coupon -> coupon.getStatus() == UserCouponStatus.RESERVED);
            if (reservedElsewhere) {
                throw ApiException.conflict("COUPON_RESERVED_BY_OTHER_ORDER",
                        "Coupon " + normalize(code) + " is reserved for another order");
            }
            throw ApiException.conflict("COUPON_NOT_APPLICABLE",
                    "Coupon " + normalize(code) + " is not available");
        }
        CouponTemplate template = templateOf(available);
        Instant now = Timestamps.now();
        if (now.isAfter(template.getEndAt())) {
            throw ApiException.conflict("COUPON_EXPIRED", "Coupon " + available.getCode() + " has expired");
        }
        available.setStatus(UserCouponStatus.RESERVED);
        available.setOrderId(orderId);
        available.setReservedAt(now);
        return toDto(userCouponRepository.save(available));
    }

    /**
     * Releases the reservation of an order. Idempotent: a coupon that is not reserved for that order
     * is left untouched and the call still succeeds.
     */
    @Transactional
    public void release(UUID userId, String code, UUID orderId) {
        List<UserCoupon> owned = userCouponRepository.findByUserIdAndCodeOrderByClaimedAtAsc(userId,
                normalize(code));
        for (UserCoupon coupon : owned) {
            if (coupon.getStatus() == UserCouponStatus.RESERVED && orderId.equals(coupon.getOrderId())) {
                releaseReservation(coupon);
            }
        }
    }

    /**
     * order.paid: every coupon reserved for the order becomes REDEEMED and emits coupon.redeemed.
     *
     * @return the number of coupons that were redeemed
     */
    @Transactional
    public int redeemReservedForOrder(UUID orderId) {
        List<UserCoupon> reserved = userCouponRepository.findByOrderIdAndStatus(orderId,
                UserCouponStatus.RESERVED);
        Instant now = Timestamps.now();
        for (UserCoupon coupon : reserved) {
            coupon.setStatus(UserCouponStatus.REDEEMED);
            coupon.setUsedAt(now);
            userCouponRepository.save(coupon);
            outboxService.enqueue(Topics.PROMOTION, EventTypes.COUPON_REDEEMED, coupon.getId(),
                    new Events.CouponRedeemed(coupon.getId(), coupon.getCode(), coupon.getUserId(), orderId, now));
        }
        return reserved.size();
    }

    /**
     * order.cancelled: every coupon reserved for the order is released and emits coupon.released.
     *
     * @return the number of coupons that were released
     */
    @Transactional
    public int releaseReservedForOrder(UUID orderId) {
        List<UserCoupon> reserved = userCouponRepository.findByOrderIdAndStatus(orderId,
                UserCouponStatus.RESERVED);
        for (UserCoupon coupon : reserved) {
            releaseReservation(coupon);
        }
        return reserved.size();
    }

    /**
     * Timer: releases every reservation that is older than the cutoff.
     *
     * @return the number of coupons that were released
     */
    @Transactional
    public int releaseStaleReservations(Instant cutoff) {
        List<UserCoupon> stale = userCouponRepository.findByStatusAndReservedAtBefore(
                UserCouponStatus.RESERVED, cutoff);
        for (UserCoupon coupon : stale) {
            releaseReservation(coupon);
        }
        return stale.size();
    }

    /**
     * Coupon part of a calculation. The coupon must belong to the caller, must be AVAILABLE, must not
     * be expired and must meet its threshold; the discount is capped at the amount that is left after
     * the promotion discount.
     */
    @Transactional(readOnly = true)
    public CouponDiscount resolveForCalculation(UUID userId, String code, long subtotalCents,
            long remainingCents) {
        List<UserCoupon> owned = ownedCoupons(userId, code);
        UserCoupon coupon = owned.stream()
                .filter(candidate -> candidate.getStatus() == UserCouponStatus.AVAILABLE)
                .findFirst()
                .orElseThrow(() -> notApplicable(owned, normalize(code)));
        CouponTemplate template = templateOf(coupon);
        if (Timestamps.now().isAfter(template.getEndAt())) {
            throw ApiException.conflict("COUPON_EXPIRED", "Coupon " + coupon.getCode() + " has expired");
        }
        long threshold = template.getThresholdCents();
        if (threshold > 0 && subtotalCents < threshold) {
            throw ApiException.conflict("COUPON_NOT_APPLICABLE",
                    "Coupon " + coupon.getCode() + " requires a subtotal of at least " + threshold);
        }
        long discount = switch (template.getType()) {
            case FIXED_OFF -> amount(template.getDiscountCents());
            case FULL_REDUCTION -> subtotalCents >= threshold ? amount(template.getDiscountCents()) : 0L;
            case PERCENT_OFF -> remainingCents * percent(template.getDiscountPercent()) / 100L;
        };
        return new CouponDiscount(coupon.getCode(), Math.min(Math.max(discount, 0L), Math.max(remainingCents, 0L)));
    }

    private void releaseReservation(UserCoupon coupon) {
        UUID orderId = coupon.getOrderId();
        Instant now = Timestamps.now();
        // RESERVED -> RELEASED, with the event that documents the release.
        coupon.setStatus(UserCouponStatus.RELEASED);
        coupon.setOrderId(null);
        coupon.setReservedAt(null);
        userCouponRepository.save(coupon);
        outboxService.enqueue(Topics.PROMOTION, EventTypes.COUPON_RELEASED, coupon.getId(),
                new Events.CouponReleased(coupon.getId(), coupon.getCode(), coupon.getUserId(), orderId, now));
        // RELEASED -> AVAILABLE in the same transaction, so that the coupon can be used again.
        coupon.setStatus(UserCouponStatus.AVAILABLE);
        userCouponRepository.save(coupon);
    }

    private List<UserCoupon> ownedCoupons(UUID userId, String code) {
        String normalized = normalize(code);
        List<UserCoupon> owned = userCouponRepository.findByUserIdAndCodeOrderByClaimedAtAsc(userId, normalized);
        if (owned.isEmpty()) {
            throw ApiException.notFound("COUPON_NOT_FOUND",
                    "The caller does not own a coupon with code " + normalized);
        }
        return owned;
    }

    private static ApiException notApplicable(List<UserCoupon> owned, String code) {
        boolean allExpired = owned.stream().allMatch(coupon -> coupon.getStatus() == UserCouponStatus.EXPIRED);
        if (allExpired) {
            return ApiException.conflict("COUPON_EXPIRED", "Coupon " + code + " has expired");
        }
        return ApiException.conflict("COUPON_NOT_APPLICABLE", "Coupon " + code + " is not available");
    }

    private static ApiException templateNotFound(String code) {
        return ApiException.notFound("COUPON_TEMPLATE_NOT_FOUND", "No coupon template with code " + code);
    }

    private CouponTemplate templateOf(UserCoupon coupon) {
        return couponTemplateRepository.findById(coupon.getTemplateId())
                .orElseThrow(() -> ApiException.notFound("COUPON_TEMPLATE_NOT_FOUND",
                        "Coupon template " + coupon.getTemplateId() + " does not exist"));
    }

    private UserCouponDto toDto(UserCoupon coupon) {
        return UserCouponDto.of(coupon, templateOf(coupon));
    }

    private PageResponse<UserCouponDto> toPage(Page<UserCoupon> page) {
        List<UserCoupon> coupons = page.getContent();
        Set<UUID> templateIds = coupons.stream().map(UserCoupon::getTemplateId).collect(Collectors.toSet());
        Map<UUID, CouponTemplate> templates = couponTemplateRepository.findAllById(templateIds).stream()
                .collect(Collectors.toMap(CouponTemplate::getId, Function.identity()));
        List<UserCouponDto> items = coupons.stream()
                .map(coupon -> UserCouponDto.of(coupon, templates.get(coupon.getTemplateId())))
                .toList();
        return PageResponse.of(items, page.getNumber(), page.getSize(), page.getTotalElements());
    }

    private static long amount(Long discountCents) {
        return discountCents == null ? 0L : discountCents;
    }

    private static long percent(Integer discountPercent) {
        return discountPercent == null ? 0L : discountPercent;
    }

    private static String normalize(String code) {
        return code == null ? "" : code.trim();
    }
}
