package com.xinxi.ecom.promotion.coupon;

import com.xinxi.ecom.commons.web.PageResponse;
import com.xinxi.ecom.promotion.support.ActiveStatus;
import com.xinxi.ecom.promotion.support.PageRequests;
import jakarta.validation.Valid;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Administration of coupon templates; the security configuration requires ROLE_admin for
 * /api/v1/admin/**.
 */
@RestController
@RequestMapping("/api/v1/admin/coupon-templates")
public class AdminCouponTemplateController {

    private static final Set<String> SORT_FIELDS = Set.of("code", "name", "type", "status", "claimedCount",
            "totalQuantity", "startAt", "endAt", "createdAt", "updatedAt");

    private final CouponTemplateService couponTemplateService;

    public AdminCouponTemplateController(CouponTemplateService couponTemplateService) {
        this.couponTemplateService = couponTemplateService;
    }

    @GetMapping
    public PageResponse<CouponTemplateDto> list(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String status) {
        return couponTemplateService.list(ActiveStatus.from(status, "status"),
                PageRequests.of(page, size, sort, SORT_FIELDS, Sort.by(Sort.Direction.DESC, "createdAt")));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CouponTemplateDto create(@Valid @RequestBody CouponTemplateRequest request) {
        return couponTemplateService.create(request);
    }

    @PutMapping("/{templateId}")
    public CouponTemplateDto update(@PathVariable UUID templateId,
            @Valid @RequestBody CouponTemplateRequest request) {
        return couponTemplateService.update(templateId, request);
    }
}
