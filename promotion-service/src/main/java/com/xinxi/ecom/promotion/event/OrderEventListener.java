package com.xinxi.ecom.promotion.event;

import com.xinxi.ecom.commons.event.EventEnvelope;
import com.xinxi.ecom.commons.event.EventTypes;
import com.xinxi.ecom.commons.event.Events;
import com.xinxi.ecom.commons.event.Topics;
import com.xinxi.ecom.commons.outbox.ProcessedEventStore;
import com.xinxi.ecom.promotion.coupon.CouponService;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * Consumes the order topic (events.md):
 *
 * <ul>
 *   <li>order.paid: the coupons reserved for the order become REDEEMED;</li>
 *   <li>order.cancelled: the coupons reserved for the order are released;</li>
 *   <li>any other event type is acknowledged and ignored.</li>
 * </ul>
 *
 * <p>The idempotency marker and the side effect share one transaction, and an event whose outcome is
 * already reflected in the state (no reserved coupon left for that order) does nothing.
 */
@Component
public class OrderEventListener {

    public static final String GROUP = "promotion-service.order";

    private static final Logger log = LoggerFactory.getLogger(OrderEventListener.class);

    private final ProcessedEventStore processedEventStore;
    private final CouponService couponService;

    public OrderEventListener(ProcessedEventStore processedEventStore, CouponService couponService) {
        this.processedEventStore = processedEventStore;
        this.couponService = couponService;
    }

    @KafkaListener(topics = Topics.ORDER, groupId = GROUP)
    @Transactional
    public void onEvent(EventEnvelope<JsonNode> event) {
        if (!processedEventStore.tryMarkProcessed(GROUP, event.eventId())) {
            log.debug("Duplicate event {} ignored", event.eventId());
            return;
        }
        String eventType = event.eventType();
        if (EventTypes.ORDER_PAID.equals(eventType)) {
            UUID orderId = event.payloadAs(Events.OrderPaid.class).orderId();
            int redeemed = couponService.redeemReservedForOrder(orderId);
            log.debug("order.paid for order {}: {} coupon(s) redeemed", orderId, redeemed);
        } else if (EventTypes.ORDER_CANCELLED.equals(eventType)) {
            UUID orderId = event.payloadAs(Events.OrderCancelled.class).orderId();
            int released = couponService.releaseReservedForOrder(orderId);
            log.debug("order.cancelled for order {}: {} coupon(s) released", orderId, released);
        } else {
            log.debug("Unknown event type {} ignored", eventType);
        }
    }
}
