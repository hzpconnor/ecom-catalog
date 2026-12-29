package com.xinxi.ecom.promotion.promotion;

import com.xinxi.ecom.commons.web.ApiException;
import com.xinxi.ecom.commons.web.PageResponse;
import com.xinxi.ecom.promotion.support.ActiveStatus;
import com.xinxi.ecom.promotion.support.Timestamps;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Administration of promotions plus the lookup of the promotions that are active at an instant.
 */
@Service
public class PromotionService {

    private final PromotionRepository promotionRepository;

    public PromotionService(PromotionRepository promotionRepository) {
        this.promotionRepository = promotionRepository;
    }

    /**
     * ACTIVE promotions whose window [startAt, endAt] contains the given instant.
     */
    @Transactional(readOnly = true)
    public List<Promotion> findActiveAt(Instant at) {
        return promotionRepository.findByStatusAndStartAtLessThanEqualAndEndAtGreaterThanEqual(
                ActiveStatus.ACTIVE, at, at);
    }

    @Transactional(readOnly = true)
    public PageResponse<PromotionDto> list(ActiveStatus status, Pageable pageable) {
        Page<Promotion> page = status == null
                ? promotionRepository.findAll(pageable)
                : promotionRepository.findByStatus(status, pageable);
        return PageResponse.of(page.getContent().stream().map(PromotionDto::from).toList(),
                page.getNumber(), page.getSize(), page.getTotalElements());
    }

    @Transactional
    public PromotionDto create(PromotionRequest request) {
        Promotion promotion = new Promotion();
        apply(promotion, request);
        Instant now = Timestamps.now();
        promotion.setCreatedAt(now);
        promotion.setUpdatedAt(now);
        return PromotionDto.from(promotionRepository.save(promotion));
    }

    @Transactional
    public PromotionDto update(UUID promotionId, PromotionRequest request) {
        Promotion promotion = promotionRepository.findById(promotionId)
                .orElseThrow(() -> notFound(promotionId));
        apply(promotion, request);
        promotion.setUpdatedAt(Timestamps.now());
        return PromotionDto.from(promotionRepository.save(promotion));
    }

    @Transactional
    public void delete(UUID promotionId) {
        Promotion promotion = promotionRepository.findById(promotionId)
                .orElseThrow(() -> notFound(promotionId));
        promotionRepository.delete(promotion);
    }

    private static ApiException notFound(UUID promotionId) {
        return ApiException.notFound("PROMOTION_NOT_FOUND", "Promotion " + promotionId + " does not exist");
    }

    private static void apply(Promotion promotion, PromotionRequest request) {
        validate(request);
        promotion.setName(request.name().trim());
        promotion.setType(request.type());
        promotion.setThresholdCents(request.thresholdCents() == null ? 0L : request.thresholdCents());
        promotion.setDiscountCents(request.discountCents());
        promotion.setDiscountPercent(request.discountPercent());
        promotion.setScopeType(request.scopeType() == null ? PromotionScope.ALL : request.scopeType());
        promotion.setScopeCategoryId(request.scopeCategoryId());
        promotion.setPriority(request.priority() == null ? 0 : request.priority());
        promotion.setStatus(request.status());
        promotion.setStartAt(request.startAt());
        promotion.setEndAt(request.endAt());
    }

    private static void validate(PromotionRequest request) {
        if (!request.endAt().isAfter(request.startAt())) {
            throw ApiException.badRequest("VALIDATION_ERROR", "endAt must be after startAt");
        }
        if (request.type() == PromotionType.FULL_REDUCTION && request.discountCents() == null) {
            throw ApiException.badRequest("VALIDATION_ERROR", "discountCents is required for FULL_REDUCTION");
        }
        if (request.type() == PromotionType.PERCENT_OFF && request.discountPercent() == null) {
            throw ApiException.badRequest("VALIDATION_ERROR", "discountPercent is required for PERCENT_OFF");
        }
        if (request.scopeType() == PromotionScope.CATEGORY && request.scopeCategoryId() == null) {
            throw ApiException.badRequest("VALIDATION_ERROR", "scopeCategoryId is required for scopeType CATEGORY");
        }
    }
}
