package com.xinxi.ecom.pricing.price;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willAnswer;

import com.xinxi.ecom.commons.event.EventTypes;
import com.xinxi.ecom.commons.event.Events;
import com.xinxi.ecom.commons.event.Topics;
import com.xinxi.ecom.commons.outbox.OutboxService;
import com.xinxi.ecom.commons.web.ApiException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PriceServiceTest {

    @Mock
    private SkuPriceRepository skuPriceRepository;

    @Mock
    private PriceHistoryRepository priceHistoryRepository;

    @Mock
    private OutboxService outboxService;

    @InjectMocks
    private PriceService priceService;

    @Test
    void setPriceCreatesTheRowTheHistoryAndTheEvent() {
        UUID skuId = UUID.randomUUID();
        given(skuPriceRepository.findById(skuId)).willReturn(Optional.empty());
        given(skuPriceRepository.save(any(SkuPrice.class))).willAnswer(invocation -> invocation.getArgument(0));

        PriceDto result = priceService.setPrice(skuId, new SetPriceRequest(1299L, "cny"), "admin-1");

        assertThat(result.skuId()).isEqualTo(skuId);
        assertThat(result.priceCents()).isEqualTo(1299L);
        assertThat(result.currency()).isEqualTo("CNY");
        then(priceHistoryRepository).should().save(any(PriceHistory.class));

        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        then(outboxService).should().enqueue(eq(Topics.PRICING), eq(EventTypes.PRICE_CHANGED), eq(skuId),
                payload.capture());
        Events.PriceChanged event = (Events.PriceChanged) payload.getValue();
        assertThat(event.priceCents()).isEqualTo(1299L);
        assertThat(event.previousPriceCents()).isNull();
        assertThat(event.currency()).isEqualTo("CNY");
    }

    @Test
    void setPriceReportsThePreviousPrice() {
        UUID skuId = UUID.randomUUID();
        SkuPrice existing = skuPrice(skuId, 500L);
        given(skuPriceRepository.findById(skuId)).willReturn(Optional.of(existing));
        given(skuPriceRepository.save(any(SkuPrice.class))).willAnswer(invocation -> invocation.getArgument(0));

        priceService.setPrice(skuId, new SetPriceRequest(400L, null), "admin-1");

        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        then(outboxService).should().enqueue(eq(Topics.PRICING), eq(EventTypes.PRICE_CHANGED), eq(skuId),
                payload.capture());
        assertThat(((Events.PriceChanged) payload.getValue()).previousPriceCents()).isEqualTo(500L);
    }

    @Test
    void setPriceIsANoOpWhenNothingChanges() {
        UUID skuId = UUID.randomUUID();
        given(skuPriceRepository.findById(skuId)).willReturn(Optional.of(skuPrice(skuId, 500L)));

        PriceDto result = priceService.setPrice(skuId, new SetPriceRequest(500L, "CNY"), "admin-1");

        assertThat(result.priceCents()).isEqualTo(500L);
        then(skuPriceRepository).shouldHaveNoMoreInteractions();
        then(priceHistoryRepository).shouldHaveNoInteractions();
        then(outboxService).shouldHaveNoInteractions();
    }

    @Test
    void setPriceRejectsANegativeAmount() {
        UUID skuId = UUID.randomUUID();

        assertThatThrownBy(() -> priceService.setPrice(skuId, new SetPriceRequest(-1L, null), "admin-1"))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code()).isEqualTo("INVALID_PRICE"));
        then(outboxService).shouldHaveNoInteractions();
    }

    @Test
    void getPriceFailsWhenTheSkuHasNoPrice() {
        UUID skuId = UUID.randomUUID();
        given(skuPriceRepository.findById(skuId)).willReturn(Optional.empty());

        assertThatThrownBy(() -> priceService.getPrice(skuId))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code()).isEqualTo("PRICE_NOT_FOUND"));
    }

    @Test
    void getPricesOmitsUnknownSkusAndKeepsTheRequestOrder() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID unknown = UUID.randomUUID();
        willAnswer(invocation -> List.of(skuPrice(second, 200L), skuPrice(first, 100L)))
                .given(skuPriceRepository).findAllById(any());

        List<PriceDto> prices = priceService.getPrices(List.of(first, unknown, second, first));

        assertThat(prices).extracting(PriceDto::skuId).containsExactly(first, second);
    }

    private static SkuPrice skuPrice(UUID skuId, long priceCents) {
        SkuPrice price = new SkuPrice();
        price.setSkuId(skuId);
        price.setPriceCents(priceCents);
        price.setCurrency("CNY");
        price.setUpdatedAt(Instant.now());
        return price;
    }
}
