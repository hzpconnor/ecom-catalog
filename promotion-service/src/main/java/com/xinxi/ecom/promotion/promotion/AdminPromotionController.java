package com.xinxi.ecom.promotion.promotion;

import com.xinxi.ecom.commons.web.PageResponse;
import com.xinxi.ecom.promotion.support.ActiveStatus;
import com.xinxi.ecom.promotion.support.PageRequests;
import jakarta.validation.Valid;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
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
 * Administration of promotions; the security configuration requires ROLE_admin for /api/v1/admin/**.
 */
@RestController
@RequestMapping("/api/v1/admin/promotions")
public class AdminPromotionController {

    private static final Set<String> SORT_FIELDS = Set.of("name", "type", "status", "priority", "startAt",
            "endAt", "createdAt", "updatedAt");

    private final PromotionService promotionService;

    public AdminPromotionController(PromotionService promotionService) {
        this.promotionService = promotionService;
    }

    @GetMapping
    public PageResponse<PromotionDto> list(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String status) {
        return promotionService.list(ActiveStatus.from(status, "status"),
                PageRequests.of(page, size, sort, SORT_FIELDS, Sort.by(Sort.Direction.DESC, "createdAt")));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PromotionDto create(@Valid @RequestBody PromotionRequest request) {
        return promotionService.create(request);
    }

    @PutMapping("/{promotionId}")
    public PromotionDto update(@PathVariable UUID promotionId, @Valid @RequestBody PromotionRequest request) {
        return promotionService.update(promotionId, request);
    }

    @DeleteMapping("/{promotionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID promotionId) {
        promotionService.delete(promotionId);
    }
}
