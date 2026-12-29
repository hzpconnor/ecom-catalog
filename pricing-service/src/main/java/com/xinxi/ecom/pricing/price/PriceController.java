package com.xinxi.ecom.pricing.price;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Anonymous read endpoints of the price contract.
 */
@RestController
@RequestMapping("/api/v1/prices")
public class PriceController {

    private final PriceService priceService;

    public PriceController(PriceService priceService) {
        this.priceService = priceService;
    }

    @GetMapping("/skus/{skuId}")
    public PriceDto getPrice(@PathVariable UUID skuId) {
        return priceService.getPrice(skuId);
    }

    @PostMapping("/skus:batch")
    public List<PriceDto> getPrices(@Valid @RequestBody SkuIdsRequest request) {
        return priceService.getPrices(request.skuIds());
    }
}
