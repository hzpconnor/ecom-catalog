package com.xinxi.ecom.pricing.price;

import com.xinxi.ecom.commons.security.CurrentUser;
import com.xinxi.ecom.commons.web.PageResponse;
import jakarta.validation.Valid;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Administration of prices; the security configuration requires ROLE_admin for /api/v1/admin/**.
 */
@RestController
@RequestMapping("/api/v1/admin/prices")
public class AdminPriceController {

    private static final Set<String> SORT_FIELDS = Set.of("skuId", "priceCents", "currency", "updatedAt");
    private static final Set<String> HISTORY_SORT_FIELDS = Set.of("effectiveAt", "priceCents");

    private final PriceService priceService;

    public AdminPriceController(PriceService priceService) {
        this.priceService = priceService;
    }

    @GetMapping
    public PageResponse<PriceDto> listPrices(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sort) {
        return priceService.listPrices(PageRequests.of(page, size, sort, SORT_FIELDS,
                Sort.by(Sort.Direction.DESC, "updatedAt")));
    }

    @PutMapping("/skus/{skuId}")
    public PriceDto setPrice(@PathVariable UUID skuId, @Valid @RequestBody SetPriceRequest request) {
        return priceService.setPrice(skuId, request, CurrentUser.requiredUserId().toString());
    }

    @GetMapping("/skus/{skuId}/history")
    public PageResponse<PriceHistoryEntry> listHistory(@PathVariable UUID skuId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return priceService.listHistory(skuId, PageRequests.of(page, size, null, HISTORY_SORT_FIELDS,
                Sort.by(Sort.Direction.DESC, "effectiveAt")));
    }
}
