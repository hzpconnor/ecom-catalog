package com.xinxi.ecom.pricing.price;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.xinxi.ecom.commons.outbox.OutboxRelay;
import com.xinxi.ecom.commons.test.AbstractInfraIT;
import com.xinxi.ecom.commons.test.JwtTestSupport;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Whole stack against embedded PostgreSQL and Kafka: HTTP contract, persistence, the outbox and the
 * price.changed event.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PricingServiceIT extends AbstractInfraIT {

    private static final UUID SEEDED_SKU = UUID.fromString("33333333-3333-4333-8333-333333333301");
    private static final UUID ADMIN_ID = UUID.fromString("22222222-2222-4222-8222-222222222299");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PriceService priceService;

    @Autowired
    private OutboxRelay outboxRelay;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    // ---- anonymous reads ----

    @Test
    void seededPriceIsReadableWithoutAToken() throws Exception {
        mockMvc.perform(get("/api/v1/prices/skus/{skuId}", SEEDED_SKU))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Request-Id"))
                .andExpect(jsonPath("$.skuId").value(SEEDED_SKU.toString()))
                .andExpect(jsonPath("$.priceCents").value(499900))
                .andExpect(jsonPath("$.currency").value("CNY"))
                .andExpect(jsonPath("$.updatedAt").isString());
    }

    @Test
    void unknownSkuHasNoPrice() throws Exception {
        mockMvc.perform(get("/api/v1/prices/skus/{skuId}", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PRICE_NOT_FOUND"))
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void batchOmitsSkusWithoutAPrice() throws Exception {
        String body = "{\"skuIds\":[\"" + SEEDED_SKU + "\",\"" + UUID.randomUUID() + "\"]}";
        mockMvc.perform(post("/api/v1/prices/skus:batch").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].skuId").value(SEEDED_SKU.toString()));
    }

    @Test
    void batchRejectsAnEmptyList() throws Exception {
        mockMvc.perform(post("/api/v1/prices/skus:batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"skuIds\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("skuIds"));
    }

    // ---- admin ----

    @Test
    void adminListRequiresAToken() throws Exception {
        mockMvc.perform(get("/api/v1/admin/prices"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void adminListForbidsACustomer() throws Exception {
        mockMvc.perform(get("/api/v1/admin/prices").with(JwtTestSupport.customer(ADMIN_ID)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void adminListReturnsThePageEnvelope() throws Exception {
        mockMvc.perform(get("/api/v1/admin/prices").with(JwtTestSupport.admin(ADMIN_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").isNumber())
                .andExpect(jsonPath("$.totalPages").isNumber());
    }

    @Test
    void adminListRejectsAnUnknownSortField() throws Exception {
        mockMvc.perform(get("/api/v1/admin/prices?sort=secret,asc").with(JwtTestSupport.admin(ADMIN_ID)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void adminListRejectsAnOversizedPage() throws Exception {
        mockMvc.perform(get("/api/v1/admin/prices?size=101").with(JwtTestSupport.admin(ADMIN_ID)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void setPriceWritesTheHistoryAndPublishesTheEvent() throws Exception {
        UUID skuId = UUID.randomUUID();

        mockMvc.perform(put("/api/v1/admin/prices/skus/{skuId}", skuId)
                        .with(JwtTestSupport.admin(ADMIN_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"priceCents\":12345,\"currency\":\"CNY\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.priceCents").value(12345))
                .andExpect(jsonPath("$.currency").value("CNY"));

        mockMvc.perform(get("/api/v1/admin/prices/skus/{skuId}/history", skuId).with(JwtTestSupport.admin(ADMIN_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].priceCents").value(12345))
                .andExpect(jsonPath("$.items[0].changedBy").value(ADMIN_ID.toString()));

        outboxRelay.relay();
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            String status = jdbcTemplate.queryForObject(
                    "select status from outbox_events where aggregate_id = ?", String.class, skuId);
            assertThat(status).isEqualTo("SENT");
        });
        String payload = jdbcTemplate.queryForObject(
                "select payload from outbox_events where aggregate_id = ?", String.class, skuId);
        assertThat(payload).contains("price.changed").contains("12345");
    }

    @Test
    void setPriceIsIdempotent() throws Exception {
        UUID skuId = UUID.randomUUID();
        String body = "{\"priceCents\":999}";

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(put("/api/v1/admin/prices/skus/{skuId}", skuId)
                            .with(JwtTestSupport.admin(ADMIN_ID))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isOk());
        }

        Integer history = jdbcTemplate.queryForObject("select count(*) from price_history where sku_id = ?",
                Integer.class, skuId);
        assertThat(history).isEqualTo(1);
    }

    @Test
    void setPriceRejectsANegativeAmount() throws Exception {
        mockMvc.perform(put("/api/v1/admin/prices/skus/{skuId}", UUID.randomUUID())
                        .with(JwtTestSupport.admin(ADMIN_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"priceCents\":-5}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PRICE"));
    }

    @Test
    void setPriceRejectsAMissingAmount() throws Exception {
        mockMvc.perform(put("/api/v1/admin/prices/skus/{skuId}", UUID.randomUUID())
                        .with(JwtTestSupport.admin(ADMIN_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("priceCents"));
    }

    // ---- persistence ----

    @Test
    void flywayCreatesTheSchemaAndSeedsTheDemoPrices() {
        Integer tables = jdbcTemplate.queryForObject("""
                select count(*) from information_schema.tables
                where table_schema = 'public'
                  and table_name in ('sku_prices', 'price_history', 'outbox_events', 'processed_events')
                """, Integer.class);
        assertThat(tables).isEqualTo(4);

        assertThat(priceService.getPrice(SEEDED_SKU).priceCents()).isEqualTo(499900L);
        assertThat(priceService.getPrices(java.util.List.of(SEEDED_SKU))).hasSize(1);
    }
}
