package com.xinxi.ecom.product.search;

import com.xinxi.ecom.commons.event.EventEnvelope;
import com.xinxi.ecom.commons.event.EventTypes;
import com.xinxi.ecom.commons.event.Events;
import com.xinxi.ecom.commons.event.Topics;
import com.xinxi.ecom.commons.outbox.ProcessedEventStore;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Consumes the catalogue events of product-service itself and refreshes the search index. The
 * idempotency marker is recorded first and the index update then runs outside a transaction, so that
 * a slow Elasticsearch cannot hold one of the five pooled database connections; a redelivery is a
 * no-op because the marker is already there.
 */
@Component
public class CatalogEventListener {

    public static final String GROUP = "product-service.catalog";

    private static final Logger log = LoggerFactory.getLogger(CatalogEventListener.class);

    private final ProcessedEventStore processedEventStore;
    private final ProductIndexer productIndexer;

    public CatalogEventListener(ProcessedEventStore processedEventStore, ProductIndexer productIndexer) {
        this.processedEventStore = processedEventStore;
        this.productIndexer = productIndexer;
    }

    @KafkaListener(topics = Topics.CATALOG, groupId = GROUP)
    public void onEvent(EventEnvelope<JsonNode> event) {
        if (!processedEventStore.tryMarkProcessed(GROUP, event.eventId())) {
            log.debug("Duplicate event {} ignored", event.eventId());
            return;
        }
        switch (event.eventType()) {
            case EventTypes.PRODUCT_CREATED, EventTypes.PRODUCT_UPDATED, EventTypes.PRODUCT_STATUS_CHANGED -> {
                UUID productId = event.payloadAs(Events.ProductChanged.class).productId();
                if (productId != null) {
                    productIndexer.indexProduct(productId);
                }
            }
            case EventTypes.PRODUCT_DELETED -> {
                UUID productId = event.payloadAs(Events.ProductDeleted.class).productId();
                if (productId != null) {
                    productIndexer.remove(productId);
                }
            }
            case EventTypes.SKU_CREATED, EventTypes.SKU_UPDATED -> {
                UUID productId = event.payloadAs(Events.SkuChanged.class).productId();
                if (productId != null) {
                    productIndexer.indexProduct(productId);
                }
            }
            case EventTypes.CATEGORY_UPDATED -> {
                UUID categoryId = event.payloadAs(Events.CategoryUpdated.class).categoryId();
                if (categoryId != null) {
                    productIndexer.indexProductsOfCategory(categoryId);
                }
            }
            default -> log.debug("Unknown event type {} ignored", event.eventType());
        }
    }
}
