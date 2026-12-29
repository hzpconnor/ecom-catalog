package com.xinxi.ecom.pricing.price;

import com.xinxi.ecom.commons.event.EventTypes;
import com.xinxi.ecom.commons.event.Events;
import com.xinxi.ecom.commons.event.Topics;
import com.xinxi.ecom.commons.outbox.OutboxService;
import com.xinxi.ecom.commons.web.ApiException;
import com.xinxi.ecom.commons.web.PageResponse;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Current prices and price history. A price change writes the new price, a history row and the
 * outbox row for {@code price.changed} in one transaction.
 */
@Service
public class PriceService {

    public static final String DEFAULT_CURRENCY = "CNY";

    private final SkuPriceRepository skuPriceRepository;
    private final PriceHistoryRepository priceHistoryRepository;
    private final OutboxService outboxService;

    public PriceService(SkuPriceRepository skuPriceRepository, PriceHistoryRepository priceHistoryRepository,
            OutboxService outboxService) {
        this.skuPriceRepository = skuPriceRepository;
        this.priceHistoryRepository = priceHistoryRepository;
        this.outboxService = outboxService;
    }

    @Transactional(readOnly = true)
    public PriceDto getPrice(UUID skuId) {
        return skuPriceRepository.findById(skuId)
                .map(PriceDto::from)
                .orElseThrow(() -> ApiException.notFound("PRICE_NOT_FOUND", "No price for SKU " + skuId));
    }

    /**
     * Prices for the SKUs that have one; SKUs without a price are omitted, duplicates collapse.
     */
    @Transactional(readOnly = true)
    public List<PriceDto> getPrices(List<UUID> skuIds) {
        Map<UUID, SkuPrice> byId = skuPriceRepository.findAllById(skuIds).stream()
                .collect(Collectors.toMap(SkuPrice::getSkuId, Function.identity()));
        return skuIds.stream()
                .distinct()
                .map(byId::get)
                .filter(Objects::nonNull)
                .map(PriceDto::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public PageResponse<PriceDto> listPrices(Pageable pageable) {
        Page<SkuPrice> page = skuPriceRepository.findAll(pageable);
        return PageResponse.of(page.getContent().stream().map(PriceDto::from).toList(),
                page.getNumber(), page.getSize(), page.getTotalElements());
    }

    /**
     * Sets the current price of a SKU. Setting the same amount and currency again is a no-op, so
     * the endpoint is idempotent and does not append a history row or an event.
     */
    @Transactional
    public PriceDto setPrice(UUID skuId, SetPriceRequest request, String changedBy) {
        long priceCents = request.priceCents();
        if (priceCents < 0) {
            throw ApiException.badRequest("INVALID_PRICE", "priceCents must not be negative");
        }
        String currency = normalizeCurrency(request.currency());
        Instant now = Instant.now();

        SkuPrice price = skuPriceRepository.findById(skuId).orElse(null);
        Long previousPriceCents = price == null ? null : price.getPriceCents();
        if (price != null && price.getPriceCents() == priceCents && currency.equals(price.getCurrency())) {
            return PriceDto.from(price);
        }
        if (price == null) {
            price = new SkuPrice();
            price.setSkuId(skuId);
        }
        price.setPriceCents(priceCents);
        price.setCurrency(currency);
        price.setUpdatedAt(now);
        SkuPrice saved = skuPriceRepository.save(price);

        PriceHistory history = new PriceHistory();
        history.setSkuId(skuId);
        history.setPriceCents(priceCents);
        history.setCurrency(currency);
        history.setChangedBy(changedBy);
        history.setEffectiveAt(now);
        priceHistoryRepository.save(history);

        outboxService.enqueue(Topics.PRICING, EventTypes.PRICE_CHANGED, skuId,
                new Events.PriceChanged(skuId, priceCents, previousPriceCents, currency, now));
        return PriceDto.from(saved);
    }

    @Transactional(readOnly = true)
    public PageResponse<PriceHistoryEntry> listHistory(UUID skuId, Pageable pageable) {
        Page<PriceHistory> page = priceHistoryRepository.findBySkuId(skuId, pageable);
        return PageResponse.of(page.getContent().stream().map(PriceHistoryEntry::from).toList(),
                page.getNumber(), page.getSize(), page.getTotalElements());
    }

    private static String normalizeCurrency(String currency) {
        if (currency == null || currency.isBlank()) {
            return DEFAULT_CURRENCY;
        }
        return currency.trim().toUpperCase(Locale.ROOT);
    }
}
