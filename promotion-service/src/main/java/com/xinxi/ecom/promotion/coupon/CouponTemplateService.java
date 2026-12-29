package com.xinxi.ecom.promotion.coupon;

import com.xinxi.ecom.commons.web.ApiException;
import com.xinxi.ecom.commons.web.PageResponse;
import com.xinxi.ecom.promotion.support.ActiveStatus;
import com.xinxi.ecom.promotion.support.Timestamps;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Administration of coupon templates. The code is unique; claimedCount is never reset.
 */
@Service
public class CouponTemplateService {

    private final CouponTemplateRepository couponTemplateRepository;

    public CouponTemplateService(CouponTemplateRepository couponTemplateRepository) {
        this.couponTemplateRepository = couponTemplateRepository;
    }

    @Transactional(readOnly = true)
    public PageResponse<CouponTemplateDto> list(ActiveStatus status, Pageable pageable) {
        Page<CouponTemplate> page = status == null
                ? couponTemplateRepository.findAll(pageable)
                : couponTemplateRepository.findByStatus(status, pageable);
        return PageResponse.of(page.getContent().stream().map(CouponTemplateDto::from).toList(),
                page.getNumber(), page.getSize(), page.getTotalElements());
    }

    @Transactional
    public CouponTemplateDto create(CouponTemplateRequest request) {
        String code = normalize(request.code());
        if (couponTemplateRepository.existsByCode(code)) {
            throw duplicate(code);
        }
        CouponTemplate template = new CouponTemplate();
        apply(template, request, code);
        Instant now = Timestamps.now();
        template.setClaimedCount(0);
        template.setCreatedAt(now);
        template.setUpdatedAt(now);
        return CouponTemplateDto.from(couponTemplateRepository.save(template));
    }

    @Transactional
    public CouponTemplateDto update(UUID templateId, CouponTemplateRequest request) {
        CouponTemplate template = couponTemplateRepository.findById(templateId)
                .orElseThrow(() -> ApiException.notFound("COUPON_TEMPLATE_NOT_FOUND",
                        "Coupon template " + templateId + " does not exist"));
        String code = normalize(request.code());
        if (!code.equals(template.getCode()) && couponTemplateRepository.existsByCode(code)) {
            throw duplicate(code);
        }
        apply(template, request, code);
        template.setUpdatedAt(Timestamps.now());
        return CouponTemplateDto.from(couponTemplateRepository.save(template));
    }

    private static ApiException duplicate(String code) {
        return ApiException.conflict("DUPLICATE_COUPON_CODE", "A coupon template with code " + code + " exists");
    }

    private static String normalize(String code) {
        return code.trim();
    }

    private static void apply(CouponTemplate template, CouponTemplateRequest request, String code) {
        validate(request);
        template.setCode(code);
        template.setName(request.name().trim());
        template.setType(request.type());
        template.setThresholdCents(request.thresholdCents() == null ? 0L : request.thresholdCents());
        template.setDiscountCents(request.discountCents());
        template.setDiscountPercent(request.discountPercent());
        template.setTotalQuantity(request.totalQuantity());
        template.setPerUserLimit(request.perUserLimit() == null ? 1 : request.perUserLimit());
        template.setStatus(request.status());
        template.setStartAt(request.startAt());
        template.setEndAt(request.endAt());
    }

    private static void validate(CouponTemplateRequest request) {
        if (!request.endAt().isAfter(request.startAt())) {
            throw ApiException.badRequest("VALIDATION_ERROR", "endAt must be after startAt");
        }
        if (request.type() == CouponType.PERCENT_OFF && request.discountPercent() == null) {
            throw ApiException.badRequest("VALIDATION_ERROR", "discountPercent is required for PERCENT_OFF");
        }
        if (request.type() != CouponType.PERCENT_OFF && request.discountCents() == null) {
            throw ApiException.badRequest("VALIDATION_ERROR",
                    "discountCents is required for " + request.type());
        }
    }
}
