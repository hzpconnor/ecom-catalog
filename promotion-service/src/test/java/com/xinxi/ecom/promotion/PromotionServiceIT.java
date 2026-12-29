package com.xinxi.ecom.promotion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.xinxi.ecom.commons.event.EventEnvelope;
import com.xinxi.ecom.commons.event.EventTypes;
import com.xinxi.ecom.commons.event.Events;
import com.xinxi.ecom.commons.event.Topics;
import com.xinxi.ecom.commons.json.EventJson;
import com.xinxi.ecom.commons.outbox.OutboxRelay;
import com.xinxi.ecom.commons.test.AbstractInfraIT;
import com.xinxi.ecom.commons.test.JwtTestSupport;
import com.xinxi.ecom.promotion.coupon.CouponReservationScheduler;
import com.xinxi.ecom.promotion.event.OrderEventListener;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;

/**
 * One integration test class for the module: the whole stack against embedded PostgreSQL and Kafka,
 * covering the HTTP contract, persistence, the outbox and the two order event consumers.
 *
 * <p>Every case uses its own identifiers and coupon codes, so the cases do not depend on an empty
 * database. Promotions created by a case are deleted afterwards, because the calculation picks the
 * best ACTIVE promotion of the whole table.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PromotionServiceIT extends AbstractInfraIT {

    private static final UUID SEEDED_PROMOTION = UUID.fromString("55555555-5555-4555-8555-555555555501");
    private static final String SEEDED_CODE = "WELCOME50";
    private static final UUID ADMIN_ID = UUID.fromString("22222222-2222-4222-8222-222222222299");
    private static final String WINDOW_START = Instant.now().minus(Duration.ofDays(1)).toString();
    private static final String WINDOW_END = Instant.now().plus(Duration.ofDays(365)).toString();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OutboxRelay outboxRelay;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private CouponReservationScheduler couponReservationScheduler;

    private final List<UUID> createdPromotions = new ArrayList<>();

    @AfterEach
    void deleteCreatedPromotions() throws Exception {
        for (UUID promotionId : createdPromotions) {
            mockMvc.perform(delete("/api/v1/admin/promotions/{promotionId}", promotionId)
                    .with(JwtTestSupport.admin(ADMIN_ID)));
        }
        createdPromotions.clear();
    }

    // ---- calculation ----

    @Nested
    class Calculation {

        @Test
        void calculateRequiresAToken() throws Exception {
            mockMvc.perform(post("/api/v1/promotions/calculate")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(calculationJson(List.of(itemJson(null, 1, 1000L)), null)))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        }

        @Test
        void theSeededPromotionApplies() throws Exception {
            String seededName = jdbcTemplate.queryForObject("select name from promotions where id = ?",
                    String.class, SEEDED_PROMOTION);
            mockMvc.perform(post("/api/v1/promotions/calculate")
                            .with(JwtTestSupport.customer(UUID.randomUUID()))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(calculationJson(List.of(itemJson(null, 1, 499900L)), null)))
                    .andExpect(status().isOk())
                    .andExpect(header().exists("X-Request-Id"))
                    .andExpect(jsonPath("$.subtotalCents").value(499900))
                    .andExpect(jsonPath("$.promotionDiscountCents").value(5000))
                    .andExpect(jsonPath("$.couponDiscountCents").value(0))
                    .andExpect(jsonPath("$.discountTotalCents").value(5000))
                    .andExpect(jsonPath("$.payableCents").value(494900))
                    .andExpect(jsonPath("$.currency").value("CNY"))
                    .andExpect(jsonPath("$.appliedPromotion.promotionId").value(SEEDED_PROMOTION.toString()))
                    .andExpect(jsonPath("$.appliedPromotion.name").value(seededName))
                    .andExpect(jsonPath("$.appliedPromotion.type").value("FULL_REDUCTION"))
                    .andExpect(jsonPath("$.appliedPromotion.discountCents").value(5000))
                    .andExpect(jsonPath("$.appliedCoupon").doesNotExist())
                    .andExpect(jsonPath("$.items[0].lineTotalCents").value(499900))
                    .andExpect(jsonPath("$.items[0].lineDiscountCents").value(5000))
                    .andExpect(jsonPath("$.items[0].linePayableCents").value(494900));
        }

        @Test
        void noPromotionAppliesBelowTheThreshold() throws Exception {
            mockMvc.perform(post("/api/v1/promotions/calculate")
                            .with(JwtTestSupport.customer(UUID.randomUUID()))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(calculationJson(List.of(itemJson(null, 2, 500L)), null)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.subtotalCents").value(1000))
                    .andExpect(jsonPath("$.promotionDiscountCents").value(0))
                    .andExpect(jsonPath("$.discountTotalCents").value(0))
                    .andExpect(jsonPath("$.payableCents").value(1000))
                    .andExpect(jsonPath("$.appliedPromotion").doesNotExist())
                    .andExpect(jsonPath("$.items[0].linePayableCents").value(1000));
        }

        @Test
        void aCouponStacksOnTopOfThePromotion() throws Exception {
            UUID userId = UUID.randomUUID();
            String code = uniqueCode();
            createTemplate(templateJson(code, "FIXED_OFF", 20000L, "5000", "null", 10, 5, "ACTIVE"));
            claim(userId, code);

            mockMvc.perform(post("/api/v1/promotions/calculate")
                            .with(JwtTestSupport.customer(userId))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(calculationJson(List.of(itemJson(null, 1, 100000L)), code)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.subtotalCents").value(100000))
                    .andExpect(jsonPath("$.promotionDiscountCents").value(5000))
                    .andExpect(jsonPath("$.couponDiscountCents").value(5000))
                    .andExpect(jsonPath("$.discountTotalCents").value(10000))
                    .andExpect(jsonPath("$.payableCents").value(90000))
                    .andExpect(jsonPath("$.appliedCoupon.code").value(code))
                    .andExpect(jsonPath("$.appliedCoupon.discountCents").value(5000))
                    .andExpect(jsonPath("$.items[0].lineDiscountCents").value(10000))
                    .andExpect(jsonPath("$.items[0].linePayableCents").value(90000));
        }

        @Test
        void theCouponThresholdIsEnforced() throws Exception {
            UUID userId = UUID.randomUUID();
            String code = uniqueCode();
            createTemplate(templateJson(code, "FIXED_OFF", 20000L, "5000", "null", 10, 5, "ACTIVE"));
            claim(userId, code);

            mockMvc.perform(post("/api/v1/promotions/calculate")
                            .with(JwtTestSupport.customer(userId))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(calculationJson(List.of(itemJson(null, 1, 1000L)), code)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("COUPON_NOT_APPLICABLE"))
                    .andExpect(jsonPath("$.status").value(409));
        }

        @Test
        void aCouponOfAnotherUserIsNotFound() throws Exception {
            String code = uniqueCode();
            createTemplate(templateJson(code, "FIXED_OFF", 20000L, "5000", "null", 10, 5, "ACTIVE"));
            claim(UUID.randomUUID(), code);

            mockMvc.perform(post("/api/v1/promotions/calculate")
                            .with(JwtTestSupport.customer(UUID.randomUUID()))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(calculationJson(List.of(itemJson(null, 1, 100000L)), code)))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("COUPON_NOT_FOUND"));
        }

        @Test
        void lineDiscountsAreProportionalAndTheLastLineTakesTheRemainder() throws Exception {
            createPromotion(promotionJson("FULL_REDUCTION", 0L, "1000", "null", "ALL", "null", 0, "ACTIVE"));

            mockMvc.perform(post("/api/v1/promotions/calculate")
                            .with(JwtTestSupport.customer(UUID.randomUUID()))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(calculationJson(List.of(
                                    itemJson(null, 1, 1000L), itemJson(null, 1, 1000L), itemJson(null, 1, 1000L)),
                                    null)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.subtotalCents").value(3000))
                    .andExpect(jsonPath("$.promotionDiscountCents").value(1000))
                    .andExpect(jsonPath("$.discountTotalCents").value(1000))
                    .andExpect(jsonPath("$.payableCents").value(2000))
                    .andExpect(jsonPath("$.items[0].lineDiscountCents").value(333))
                    .andExpect(jsonPath("$.items[1].lineDiscountCents").value(333))
                    .andExpect(jsonPath("$.items[2].lineDiscountCents").value(334))
                    .andExpect(jsonPath("$.items[0].linePayableCents").value(667))
                    .andExpect(jsonPath("$.items[1].linePayableCents").value(667))
                    .andExpect(jsonPath("$.items[2].linePayableCents").value(666));
        }

        @Test
        void theTotalDiscountNeverExceedsTheSubtotal() throws Exception {
            createPromotion(promotionJson("FULL_REDUCTION", 0L, "999999", "null", "ALL", "null", 0, "ACTIVE"));

            mockMvc.perform(post("/api/v1/promotions/calculate")
                            .with(JwtTestSupport.customer(UUID.randomUUID()))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(calculationJson(List.of(itemJson(null, 1, 1000L), itemJson(null, 1, 2000L)),
                                    null)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.subtotalCents").value(3000))
                    .andExpect(jsonPath("$.promotionDiscountCents").value(3000))
                    .andExpect(jsonPath("$.discountTotalCents").value(3000))
                    .andExpect(jsonPath("$.payableCents").value(0))
                    .andExpect(jsonPath("$.items[0].linePayableCents").value(0))
                    .andExpect(jsonPath("$.items[1].linePayableCents").value(0));
        }

        @Test
        void aCategoryScopeOnlyCountsTheEligibleLines() throws Exception {
            UUID categoryId = UUID.randomUUID();
            createPromotion(promotionJson("FULL_REDUCTION", 0L, "1000", "null", "CATEGORY",
                    "\"" + categoryId + "\"", 0, "ACTIVE"));

            mockMvc.perform(post("/api/v1/promotions/calculate")
                            .with(JwtTestSupport.customer(UUID.randomUUID()))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(calculationJson(List.of(
                                    itemJson(categoryId, 1, 2000L), itemJson(UUID.randomUUID(), 1, 1000L)), null)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.subtotalCents").value(3000))
                    .andExpect(jsonPath("$.promotionDiscountCents").value(1000))
                    .andExpect(jsonPath("$.items[0].lineDiscountCents").value(666))
                    .andExpect(jsonPath("$.items[1].lineDiscountCents").value(334));
        }

        @Test
        void anEmptyItemListIsRejected() throws Exception {
            mockMvc.perform(post("/api/v1/promotions/calculate")
                            .with(JwtTestSupport.customer(UUID.randomUUID()))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"items\":[]}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.errors[0].field").value("items"));
        }

        @Test
        void anInvalidQuantityIsRejected() throws Exception {
            mockMvc.perform(post("/api/v1/promotions/calculate")
                            .with(JwtTestSupport.customer(UUID.randomUUID()))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(calculationJson(List.of(itemJson(null, 0, 1000L)), null)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
    }

    // ---- claim ----

    @Nested
    class Claim {

        @Test
        void claimRequiresAToken() throws Exception {
            mockMvc.perform(post("/api/v1/promotions/coupons/claim")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"code\":\"" + SEEDED_CODE + "\"}"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        }

        @Test
        void claimCreatesAnAvailableCoupon() throws Exception {
            UUID userId = UUID.randomUUID();
            String code = uniqueCode();
            UUID templateId = createTemplate(templateJson(code, "FIXED_OFF", 20000L, "5000", "null", 10, 1,
                    "ACTIVE"));

            mockMvc.perform(post("/api/v1/promotions/coupons/claim")
                            .with(JwtTestSupport.customer(userId))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"code\":\"" + code + "\"}"))
                    .andExpect(status().isCreated())
                    .andExpect(header().exists("X-Request-Id"))
                    .andExpect(jsonPath("$.id").isString())
                    .andExpect(jsonPath("$.templateId").value(templateId.toString()))
                    .andExpect(jsonPath("$.code").value(code))
                    .andExpect(jsonPath("$.name").value("IT coupon"))
                    .andExpect(jsonPath("$.type").value("FIXED_OFF"))
                    .andExpect(jsonPath("$.thresholdCents").value(20000))
                    .andExpect(jsonPath("$.discountCents").value(5000))
                    .andExpect(jsonPath("$.discountPercent").doesNotExist())
                    .andExpect(jsonPath("$.userId").value(userId.toString()))
                    .andExpect(jsonPath("$.status").value("AVAILABLE"))
                    .andExpect(jsonPath("$.orderId").doesNotExist())
                    .andExpect(jsonPath("$.claimedAt").isString())
                    .andExpect(jsonPath("$.reservedAt").doesNotExist())
                    .andExpect(jsonPath("$.usedAt").doesNotExist())
                    .andExpect(jsonPath("$.expiresAt").isString());

            assertThat(jdbcTemplate.queryForObject(
                    "select claimed_count from coupon_templates where id = ?", Integer.class, templateId))
                    .isEqualTo(1);
        }

        @Test
        void theClaimEventIsPublished() throws Exception {
            UUID userId = UUID.randomUUID();
            String code = uniqueCode();
            createTemplate(templateJson(code, "FIXED_OFF", 20000L, "5000", "null", 10, 1, "ACTIVE"));
            UUID userCouponId = claim(userId, code);

            outboxRelay.relay();

            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(
                    outboxStatuses(userCouponId, EventTypes.COUPON_CLAIMED)).containsExactly("SENT"));
            String payload = jdbcTemplate.queryForObject(
                    "select payload from outbox_events where aggregate_id = ? and event_type = ?",
                    String.class, userCouponId, EventTypes.COUPON_CLAIMED);
            assertThat(payload).contains("coupon.claimed").contains(code).contains(userId.toString());
        }

        @Test
        void aSecondClaimOfTheSameTemplateIsRejected() throws Exception {
            UUID userId = UUID.randomUUID();
            String code = uniqueCode();
            createTemplate(templateJson(code, "FIXED_OFF", 20000L, "5000", "null", 10, 1, "ACTIVE"));
            claim(userId, code);

            mockMvc.perform(post("/api/v1/promotions/coupons/claim")
                            .with(JwtTestSupport.customer(userId))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"code\":\"" + code + "\"}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("COUPON_ALREADY_CLAIMED"));
        }

        @Test
        void anExhaustedTemplateIsRejected() throws Exception {
            String code = uniqueCode();
            createTemplate(templateJson(code, "FIXED_OFF", 20000L, "5000", "null", 1, 5, "ACTIVE"));
            claim(UUID.randomUUID(), code);

            mockMvc.perform(post("/api/v1/promotions/coupons/claim")
                            .with(JwtTestSupport.customer(UUID.randomUUID()))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"code\":\"" + code + "\"}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("COUPON_LIMIT_REACHED"));
        }

        @Test
        void anUnknownCodeIsNotFound() throws Exception {
            mockMvc.perform(post("/api/v1/promotions/coupons/claim")
                            .with(JwtTestSupport.customer(UUID.randomUUID()))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"code\":\"" + uniqueCode() + "\"}"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("COUPON_TEMPLATE_NOT_FOUND"));
        }

        @Test
        void anInactiveTemplateIsNotClaimable() throws Exception {
            String code = uniqueCode();
            createTemplate(templateJson(code, "FIXED_OFF", 20000L, "5000", "null", 10, 1, "INACTIVE"));

            mockMvc.perform(post("/api/v1/promotions/coupons/claim")
                            .with(JwtTestSupport.customer(UUID.randomUUID()))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"code\":\"" + code + "\"}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("COUPON_NOT_CLAIMABLE"));
        }

        @Test
        void aBlankCodeIsRejected() throws Exception {
            mockMvc.perform(post("/api/v1/promotions/coupons/claim")
                            .with(JwtTestSupport.customer(UUID.randomUUID()))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"code\":\"\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
    }

    // ---- reserve and release ----

    @Nested
    class ReserveAndRelease {

        @Test
        void reserveIsIdempotentOnCodeAndOrderId() throws Exception {
            UUID userId = UUID.randomUUID();
            UUID orderId = UUID.randomUUID();
            String code = uniqueCode();
            createTemplate(templateJson(code, "FIXED_OFF", 20000L, "5000", "null", 10, 5, "ACTIVE"));
            claim(userId, code);

            MvcResult first = reserve(userId, code, orderId);
            assertThat(json(first).path("status").asString()).isEqualTo("RESERVED");
            assertThat(json(first).path("orderId").asString()).isEqualTo(orderId.toString());
            assertThat(json(first).path("reservedAt").asString()).isNotEmpty();

            MvcResult second = reserve(userId, code, orderId);
            assertThat(json(second).path("id").asString()).isEqualTo(json(first).path("id").asString());
            assertThat(json(second).path("reservedAt").asString())
                    .isEqualTo(json(first).path("reservedAt").asString());
        }

        @Test
        void reserveRejectsAnotherOrder() throws Exception {
            UUID userId = UUID.randomUUID();
            String code = uniqueCode();
            createTemplate(templateJson(code, "FIXED_OFF", 20000L, "5000", "null", 10, 5, "ACTIVE"));
            claim(userId, code);
            reserve(userId, code, UUID.randomUUID());

            mockMvc.perform(post("/api/v1/promotions/coupons/reserve")
                            .with(JwtTestSupport.customer(userId))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"code\":\"" + code + "\",\"orderId\":\"" + UUID.randomUUID() + "\"}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("COUPON_RESERVED_BY_OTHER_ORDER"));
        }

        @Test
        void reserveRejectsACouponTheCallerDoesNotOwn() throws Exception {
            String code = uniqueCode();
            createTemplate(templateJson(code, "FIXED_OFF", 20000L, "5000", "null", 10, 5, "ACTIVE"));
            claim(UUID.randomUUID(), code);

            mockMvc.perform(post("/api/v1/promotions/coupons/reserve")
                            .with(JwtTestSupport.customer(UUID.randomUUID()))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"code\":\"" + code + "\",\"orderId\":\"" + UUID.randomUUID() + "\"}"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("COUPON_NOT_FOUND"));
        }

        @Test
        void reserveRejectsACouponThatIsNotAvailable() throws Exception {
            UUID userId = UUID.randomUUID();
            UUID orderId = UUID.randomUUID();
            String code = uniqueCode();
            createTemplate(templateJson(code, "FIXED_OFF", 20000L, "5000", "null", 10, 5, "ACTIVE"));
            UUID userCouponId = claim(userId, code);
            reserve(userId, code, orderId);
            jdbcTemplate.update("update user_coupons set status = 'REDEEMED' where id = ?", userCouponId);

            mockMvc.perform(post("/api/v1/promotions/coupons/reserve")
                            .with(JwtTestSupport.customer(userId))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"code\":\"" + code + "\",\"orderId\":\"" + UUID.randomUUID() + "\"}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("COUPON_NOT_APPLICABLE"));
        }

        @Test
        void releaseMakesTheCouponAvailableAgainAndIsIdempotent() throws Exception {
            UUID userId = UUID.randomUUID();
            UUID orderId = UUID.randomUUID();
            String code = uniqueCode();
            createTemplate(templateJson(code, "FIXED_OFF", 20000L, "5000", "null", 10, 5, "ACTIVE"));
            UUID userCouponId = claim(userId, code);
            reserve(userId, code, orderId);

            release(userId, code, orderId);

            assertThat(couponStatus(userCouponId)).isEqualTo("AVAILABLE");
            assertThat(jdbcTemplate.queryForObject("select order_id from user_coupons where id = ?",
                    UUID.class, userCouponId)).isNull();
            assertThat(outboxCount(userCouponId, EventTypes.COUPON_RELEASED)).isEqualTo(1);

            release(userId, code, orderId);

            assertThat(outboxCount(userCouponId, EventTypes.COUPON_RELEASED)).isEqualTo(1);

            outboxRelay.relay();
            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(
                    outboxStatuses(userCouponId, EventTypes.COUPON_RELEASED)).containsExactly("SENT"));
        }

        @Test
        void releaseOfAnotherOrderIsANoOp() throws Exception {
            UUID userId = UUID.randomUUID();
            UUID orderId = UUID.randomUUID();
            String code = uniqueCode();
            createTemplate(templateJson(code, "FIXED_OFF", 20000L, "5000", "null", 10, 5, "ACTIVE"));
            UUID userCouponId = claim(userId, code);
            reserve(userId, code, orderId);

            release(userId, code, UUID.randomUUID());

            assertThat(couponStatus(userCouponId)).isEqualTo("RESERVED");
            assertThat(outboxCount(userCouponId, EventTypes.COUPON_RELEASED)).isZero();
        }

        @Test
        void releaseOfAnUnknownCouponIsANoOp() throws Exception {
            mockMvc.perform(post("/api/v1/promotions/coupons/release")
                            .with(JwtTestSupport.customer(UUID.randomUUID()))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"code\":\"" + uniqueCode() + "\",\"orderId\":\"" + UUID.randomUUID() + "\"}"))
                    .andExpect(status().isNoContent());
        }

        @Test
        void reserveRequiresAToken() throws Exception {
            mockMvc.perform(post("/api/v1/promotions/coupons/reserve")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"code\":\"" + SEEDED_CODE + "\",\"orderId\":\"" + UUID.randomUUID() + "\"}"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        }
    }

    // ---- my coupons ----

    @Nested
    class MyCoupons {

        @Test
        void listMineRequiresAToken() throws Exception {
            mockMvc.perform(get("/api/v1/users/me/coupons"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        }

        @Test
        void listMineReturnsThePageEnvelopeAndTheStatusFilter() throws Exception {
            UUID userId = UUID.randomUUID();
            String code = uniqueCode();
            createTemplate(templateJson(code, "FIXED_OFF", 20000L, "5000", "null", 10, 5, "ACTIVE"));
            UUID userCouponId = claim(userId, code);

            mockMvc.perform(get("/api/v1/users/me/coupons").with(JwtTestSupport.customer(userId)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items").isArray())
                    .andExpect(jsonPath("$.page").value(0))
                    .andExpect(jsonPath("$.size").value(20))
                    .andExpect(jsonPath("$.totalElements").value(1))
                    .andExpect(jsonPath("$.totalPages").value(1))
                    .andExpect(jsonPath("$.items[0].id").value(userCouponId.toString()))
                    .andExpect(jsonPath("$.items[0].code").value(code))
                    .andExpect(jsonPath("$.items[0].name").value("IT coupon"))
                    .andExpect(jsonPath("$.items[0].status").value("AVAILABLE"));

            mockMvc.perform(get("/api/v1/users/me/coupons?status=AVAILABLE").with(JwtTestSupport.customer(userId)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(1));

            mockMvc.perform(get("/api/v1/users/me/coupons?status=REDEEMED").with(JwtTestSupport.customer(userId)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(0))
                    .andExpect(jsonPath("$.items").isEmpty());
        }

        @Test
        void listMineRejectsAnUnknownStatusAndSortField() throws Exception {
            UUID userId = UUID.randomUUID();
            mockMvc.perform(get("/api/v1/users/me/coupons?status=NOPE").with(JwtTestSupport.customer(userId)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

            mockMvc.perform(get("/api/v1/users/me/coupons?sort=secret,asc").with(JwtTestSupport.customer(userId)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
    }

    // ---- admin: promotions ----

    @Nested
    class AdminPromotions {

        @Test
        void theAdminEndpointsRequireAnAdminToken() throws Exception {
            mockMvc.perform(get("/api/v1/admin/promotions"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

            mockMvc.perform(get("/api/v1/admin/promotions").with(JwtTestSupport.customer(ADMIN_ID)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }

        @Test
        void createListUpdateAndDelete() throws Exception {
            UUID promotionId = createPromotion(promotionJson("FULL_REDUCTION", 50000L, "5000", "null", "ALL",
                    "null", 10, "ACTIVE"));

            MvcResult list = mockMvc.perform(get("/api/v1/admin/promotions?size=100")
                            .with(JwtTestSupport.admin(ADMIN_ID)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items").isArray())
                    .andExpect(jsonPath("$.page").value(0))
                    .andExpect(jsonPath("$.size").value(100))
                    .andExpect(jsonPath("$.totalElements").isNumber())
                    .andExpect(jsonPath("$.totalPages").isNumber())
                    .andReturn();
            assertThat(containsId(list, promotionId)).isTrue();

            mockMvc.perform(put("/api/v1/admin/promotions/{promotionId}", promotionId)
                            .with(JwtTestSupport.admin(ADMIN_ID))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(promotionJson("PERCENT_OFF", 0L, "null", "15", "ALL", "null", 3, "INACTIVE")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(promotionId.toString()))
                    .andExpect(jsonPath("$.type").value("PERCENT_OFF"))
                    .andExpect(jsonPath("$.discountPercent").value(15))
                    .andExpect(jsonPath("$.status").value("INACTIVE"))
                    .andExpect(jsonPath("$.priority").value(3));

            mockMvc.perform(delete("/api/v1/admin/promotions/{promotionId}", promotionId)
                            .with(JwtTestSupport.admin(ADMIN_ID)))
                    .andExpect(status().isNoContent());

            mockMvc.perform(delete("/api/v1/admin/promotions/{promotionId}", promotionId)
                            .with(JwtTestSupport.admin(ADMIN_ID)))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("PROMOTION_NOT_FOUND"));
        }

        @Test
        void anInvalidPathVariableIsRejected() throws Exception {
            mockMvc.perform(delete("/api/v1/admin/promotions/not-a-uuid").with(JwtTestSupport.admin(ADMIN_ID)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }

        @Test
        void anUnknownPromotionIsNotFound() throws Exception {
            mockMvc.perform(put("/api/v1/admin/promotions/{promotionId}", UUID.randomUUID())
                            .with(JwtTestSupport.admin(ADMIN_ID))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(promotionJson("FULL_REDUCTION", 0L, "100", "null", "ALL", "null", 0, "ACTIVE")))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("PROMOTION_NOT_FOUND"));
        }

        @Test
        void theListRejectsAnUnknownSortFieldAndAnOversizedPage() throws Exception {
            mockMvc.perform(get("/api/v1/admin/promotions?sort=secret,asc").with(JwtTestSupport.admin(ADMIN_ID)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

            mockMvc.perform(get("/api/v1/admin/promotions?size=101").with(JwtTestSupport.admin(ADMIN_ID)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }

        @Test
        void aMissingFieldIsRejected() throws Exception {
            mockMvc.perform(post("/api/v1/admin/promotions")
                            .with(JwtTestSupport.admin(ADMIN_ID))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"x\",\"type\":\"FULL_REDUCTION\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.errors").isArray())
                    .andExpect(jsonPath("$.errors[?(@.field == 'status')]").exists());
        }
    }

    // ---- admin: coupon templates ----

    @Nested
    class AdminCouponTemplates {

        @Test
        void theAdminEndpointsRequireAnAdminToken() throws Exception {
            mockMvc.perform(get("/api/v1/admin/coupon-templates"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

            mockMvc.perform(get("/api/v1/admin/coupon-templates").with(JwtTestSupport.customer(ADMIN_ID)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }

        @Test
        void createListAndUpdate() throws Exception {
            String code = uniqueCode();
            UUID templateId = createTemplate(templateJson(code, "FIXED_OFF", 20000L, "5000", "null", 100, 2,
                    "ACTIVE"));

            mockMvc.perform(get("/api/v1/admin/coupon-templates?size=100").with(JwtTestSupport.admin(ADMIN_ID)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items").isArray())
                    .andExpect(jsonPath("$.page").value(0))
                    .andExpect(jsonPath("$.size").value(100))
                    .andExpect(jsonPath("$.totalElements").isNumber());

            mockMvc.perform(put("/api/v1/admin/coupon-templates/{templateId}", templateId)
                            .with(JwtTestSupport.admin(ADMIN_ID))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(templateJson(code, "PERCENT_OFF", 0L, "null", "20", 100, 2, "INACTIVE")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(templateId.toString()))
                    .andExpect(jsonPath("$.type").value("PERCENT_OFF"))
                    .andExpect(jsonPath("$.discountPercent").value(20))
                    .andExpect(jsonPath("$.status").value("INACTIVE"))
                    .andExpect(jsonPath("$.claimedCount").value(0));
        }

        @Test
        void aDuplicateCodeIsRejected() throws Exception {
            String code = uniqueCode();
            createTemplate(templateJson(code, "FIXED_OFF", 20000L, "5000", "null", 100, 1, "ACTIVE"));

            mockMvc.perform(post("/api/v1/admin/coupon-templates")
                            .with(JwtTestSupport.admin(ADMIN_ID))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(templateJson(code, "FIXED_OFF", 20000L, "5000", "null", 100, 1, "ACTIVE")))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("DUPLICATE_COUPON_CODE"));
        }

        @Test
        void anUnknownTemplateIsNotFound() throws Exception {
            mockMvc.perform(put("/api/v1/admin/coupon-templates/{templateId}", UUID.randomUUID())
                            .with(JwtTestSupport.admin(ADMIN_ID))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(templateJson(uniqueCode(), "FIXED_OFF", 0L, "5000", "null", 100, 1, "ACTIVE")))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("COUPON_TEMPLATE_NOT_FOUND"));
        }

        @Test
        void aTypeWithoutItsDiscountFieldIsRejected() throws Exception {
            mockMvc.perform(post("/api/v1/admin/coupon-templates")
                            .with(JwtTestSupport.admin(ADMIN_ID))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(templateJson(uniqueCode(), "PERCENT_OFF", 0L, "null", "null", 100, 1,
                                    "ACTIVE")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
    }

    // ---- admin: user coupons ----

    @Nested
    class AdminCoupons {

        @Test
        void theAdminEndpointRequiresAnAdminToken() throws Exception {
            mockMvc.perform(get("/api/v1/admin/coupons"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

            mockMvc.perform(get("/api/v1/admin/coupons").with(JwtTestSupport.customer(ADMIN_ID)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }

        @Test
        void theListIsFilteredByUserIdStatusAndCode() throws Exception {
            UUID userId = UUID.randomUUID();
            String code = uniqueCode();
            createTemplate(templateJson(code, "FIXED_OFF", 20000L, "5000", "null", 10, 5, "ACTIVE"));
            UUID userCouponId = claim(userId, code);

            mockMvc.perform(get("/api/v1/admin/coupons")
                            .param("userId", userId.toString())
                            .param("code", code)
                            .with(JwtTestSupport.admin(ADMIN_ID)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(1))
                    .andExpect(jsonPath("$.items[0].id").value(userCouponId.toString()))
                    .andExpect(jsonPath("$.items[0].userId").value(userId.toString()));

            mockMvc.perform(get("/api/v1/admin/coupons")
                            .param("userId", userId.toString())
                            .param("status", "AVAILABLE")
                            .with(JwtTestSupport.admin(ADMIN_ID)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(1));

            mockMvc.perform(get("/api/v1/admin/coupons")
                            .param("userId", userId.toString())
                            .param("status", "REDEEMED")
                            .with(JwtTestSupport.admin(ADMIN_ID)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(0))
                    .andExpect(jsonPath("$.items").isEmpty());
        }

        @Test
        void anInvalidFilterIsRejected() throws Exception {
            mockMvc.perform(get("/api/v1/admin/coupons")
                            .param("userId", "not-a-uuid")
                            .with(JwtTestSupport.admin(ADMIN_ID)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
    }

    // ---- order events ----

    @Nested
    class OrderEvents {

        @Test
        void orderPaidRedeemsTheReservedCouponOnce() throws Exception {
            UUID userId = UUID.randomUUID();
            UUID orderId = UUID.randomUUID();
            String code = uniqueCode();
            createTemplate(templateJson(code, "FIXED_OFF", 20000L, "5000", "null", 10, 5, "ACTIVE"));
            UUID userCouponId = claim(userId, code);
            reserve(userId, code, orderId);

            UUID eventId = UUID.randomUUID();
            String envelope = orderPaidJson(eventId, orderId, userId, code);
            kafkaTemplate.send(Topics.ORDER, orderId.toString(), envelope).get();
            kafkaTemplate.send(Topics.ORDER, orderId.toString(), envelope).get();
            UUID markerEventId = UUID.randomUUID();
            kafkaTemplate.send(Topics.ORDER, orderId.toString(), unknownEventJson(markerEventId, orderId)).get();

            await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                    assertThat(couponStatus(userCouponId)).isEqualTo("REDEEMED"));
            await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                    assertThat(processedEventCount(markerEventId)).isEqualTo(1));

            assertThat(processedEventCount(eventId)).isEqualTo(1);
            assertThat(outboxCount(userCouponId, EventTypes.COUPON_REDEEMED)).isEqualTo(1);

            outboxRelay.relay();
            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(
                    outboxStatuses(userCouponId, EventTypes.COUPON_REDEEMED)).containsExactly("SENT"));
        }

        @Test
        void orderCancelledReleasesTheReservedCoupon() throws Exception {
            UUID userId = UUID.randomUUID();
            UUID orderId = UUID.randomUUID();
            String code = uniqueCode();
            createTemplate(templateJson(code, "FIXED_OFF", 20000L, "5000", "null", 10, 5, "ACTIVE"));
            UUID userCouponId = claim(userId, code);
            reserve(userId, code, orderId);

            UUID eventId = UUID.randomUUID();
            kafkaTemplate.send(Topics.ORDER, orderId.toString(),
                    orderCancelledJson(eventId, orderId, userId, code)).get();

            await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                    assertThat(couponStatus(userCouponId)).isEqualTo("AVAILABLE"));
            assertThat(processedEventCount(eventId)).isEqualTo(1);
            assertThat(outboxCount(userCouponId, EventTypes.COUPON_RELEASED)).isEqualTo(1);

            outboxRelay.relay();
            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(
                    outboxStatuses(userCouponId, EventTypes.COUPON_RELEASED)).containsExactly("SENT"));
        }

        @Test
        void anUnknownEventTypeIsAcknowledgedAndIgnored() throws Exception {
            UUID userId = UUID.randomUUID();
            UUID orderId = UUID.randomUUID();
            String code = uniqueCode();
            createTemplate(templateJson(code, "FIXED_OFF", 20000L, "5000", "null", 10, 5, "ACTIVE"));
            UUID userCouponId = claim(userId, code);
            reserve(userId, code, orderId);

            UUID eventId = UUID.randomUUID();
            kafkaTemplate.send(Topics.ORDER, orderId.toString(), unknownEventJson(eventId, orderId)).get();

            await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                    assertThat(processedEventCount(eventId)).isEqualTo(1));
            assertThat(couponStatus(userCouponId)).isEqualTo("RESERVED");
        }
    }

    // ---- timer ----

    @Nested
    class ReservationTimer {

        @Test
        void aReservationOlderThanThirtyMinutesIsReleased() throws Exception {
            UUID userId = UUID.randomUUID();
            UUID orderId = UUID.randomUUID();
            String code = uniqueCode();
            createTemplate(templateJson(code, "FIXED_OFF", 20000L, "5000", "null", 10, 5, "ACTIVE"));
            UUID userCouponId = claim(userId, code);
            reserve(userId, code, orderId);
            jdbcTemplate.update("update user_coupons set reserved_at = now() - interval '31 minutes' where id = ?",
                    userCouponId);

            couponReservationScheduler.releaseStaleReservations();

            assertThat(couponStatus(userCouponId)).isEqualTo("AVAILABLE");
            assertThat(outboxCount(userCouponId, EventTypes.COUPON_RELEASED)).isEqualTo(1);
        }
    }

    // ---- persistence ----

    @Test
    void flywayCreatesTheSchemaAndSeedsTheDemoData() {
        Integer tables = jdbcTemplate.queryForObject("""
                select count(*) from information_schema.tables
                where table_schema = 'public'
                  and table_name in ('promotions', 'coupon_templates', 'user_coupons', 'outbox_events',
                                      'processed_events')
                """, Integer.class);
        assertThat(tables).isEqualTo(5);

        Map<String, Object> promotion = jdbcTemplate.queryForMap("select * from promotions where id = ?",
                SEEDED_PROMOTION);
        // The display name is localized by V3__localize_demo_names.sql; the test only checks that the
        // migration replaced the ASCII seed of V2, because the contract value is not ASCII.
        assertThat((String) promotion.get("name")).isNotBlank().isNotEqualTo("Save 50 on 500");
        assertThat(promotion.get("type")).isEqualTo("FULL_REDUCTION");
        assertThat(promotion.get("threshold_cents")).isEqualTo(50000L);
        assertThat(promotion.get("discount_cents")).isEqualTo(5000L);
        assertThat(promotion.get("discount_percent")).isNull();
        assertThat(promotion.get("scope_type")).isEqualTo("ALL");
        assertThat(promotion.get("scope_category_id")).isNull();
        assertThat(promotion.get("priority")).isEqualTo(10);
        assertThat(promotion.get("status")).isEqualTo("ACTIVE");

        Map<String, Object> template = jdbcTemplate.queryForMap("select * from coupon_templates where code = ?",
                SEEDED_CODE);
        assertThat((String) template.get("name")).isNotBlank().isNotEqualTo("Welcome coupon");
        assertThat(template.get("type")).isEqualTo("FIXED_OFF");
        assertThat(template.get("threshold_cents")).isEqualTo(20000L);
        assertThat(template.get("discount_cents")).isEqualTo(5000L);
        assertThat(template.get("discount_percent")).isNull();
        assertThat(template.get("total_quantity")).isEqualTo(1000);
        assertThat(template.get("per_user_limit")).isEqualTo(1);
        assertThat(template.get("status")).isEqualTo("ACTIVE");
    }

    // ---- helpers ----

    private static String uniqueCode() {
        return "IT" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase(Locale.ROOT);
    }

    private static JsonNode json(MvcResult result) throws Exception {
        return EventJson.mapper().readTree(result.getResponse().getContentAsByteArray());
    }

    private static boolean containsId(MvcResult result, UUID id) throws Exception {
        for (JsonNode item : json(result).path("items")) {
            if (id.toString().equals(item.path("id").asString())) {
                return true;
            }
        }
        return false;
    }

    private static String itemJson(UUID categoryId, int quantity, long unitPriceCents) {
        return "{\"skuId\":\"" + UUID.randomUUID() + "\",\"categoryId\":"
                + (categoryId == null ? "null" : "\"" + categoryId + "\"")
                + ",\"quantity\":" + quantity + ",\"unitPriceCents\":" + unitPriceCents + "}";
    }

    private static String calculationJson(List<String> items, String couponCode) {
        return "{\"items\":[" + String.join(",", items) + "],\"couponCode\":"
                + (couponCode == null ? "null" : "\"" + couponCode + "\"") + "}";
    }

    private static String promotionJson(String type, long thresholdCents, String discountCents,
            String discountPercent, String scopeType, String scopeCategoryId, int priority, String lifecycle) {
        return """
                {"name":"IT promotion","type":"%s","thresholdCents":%d,"discountCents":%s,"discountPercent":%s,
                 "scopeType":"%s","scopeCategoryId":%s,"priority":%d,"status":"%s","startAt":"%s","endAt":"%s"}
                """.formatted(type, thresholdCents, discountCents, discountPercent, scopeType, scopeCategoryId,
                priority, lifecycle, WINDOW_START, WINDOW_END);
    }

    private static String templateJson(String code, String type, long thresholdCents, String discountCents,
            String discountPercent, int totalQuantity, int perUserLimit, String lifecycle) {
        return """
                {"code":"%s","name":"IT coupon","type":"%s","thresholdCents":%d,"discountCents":%s,
                 "discountPercent":%s,"totalQuantity":%d,"perUserLimit":%d,"status":"%s",
                 "startAt":"%s","endAt":"%s"}
                """.formatted(code, type, thresholdCents, discountCents, discountPercent, totalQuantity,
                perUserLimit, lifecycle, WINDOW_START, WINDOW_END);
    }

    private static String orderPaidJson(UUID eventId, UUID orderId, UUID userId, String couponCode) {
        Events.OrderPaid payload = new Events.OrderPaid(orderId, "ORD20261229000001", userId, UUID.randomUUID(),
                10000L, "CNY", couponCode, List.of(), null, Instant.now());
        return EventJson.toJson(new EventEnvelope<>(eventId, EventTypes.ORDER_PAID, Instant.now(), orderId, 1,
                null, payload));
    }

    private static String orderCancelledJson(UUID eventId, UUID orderId, UUID userId, String couponCode) {
        Events.OrderCancelled payload = new Events.OrderCancelled(orderId, "ORD20261229000002", userId,
                "USER_CANCELLED", couponCode, List.of(), Instant.now());
        return EventJson.toJson(new EventEnvelope<>(eventId, EventTypes.ORDER_CANCELLED, Instant.now(), orderId, 1,
                null, payload));
    }

    private static String unknownEventJson(UUID eventId, UUID orderId) {
        return EventJson.toJson(new EventEnvelope<>(eventId, "order.something-unknown", Instant.now(), orderId, 1,
                null, Map.of("orderId", orderId.toString())));
    }

    private UUID createPromotion(String body) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/admin/promotions")
                        .with(JwtTestSupport.admin(ADMIN_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        UUID promotionId = UUID.fromString(json(result).path("id").asString());
        createdPromotions.add(promotionId);
        return promotionId;
    }

    private UUID createTemplate(String body) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/admin/coupon-templates")
                        .with(JwtTestSupport.admin(ADMIN_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(json(result).path("id").asString());
    }

    private UUID claim(UUID userId, String code) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/promotions/coupons/claim")
                        .with(JwtTestSupport.customer(userId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(json(result).path("id").asString());
    }

    private MvcResult reserve(UUID userId, String code, UUID orderId) throws Exception {
        return mockMvc.perform(post("/api/v1/promotions/coupons/reserve")
                        .with(JwtTestSupport.customer(userId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\",\"orderId\":\"" + orderId + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
    }

    private void release(UUID userId, String code, UUID orderId) throws Exception {
        mockMvc.perform(post("/api/v1/promotions/coupons/release")
                        .with(JwtTestSupport.customer(userId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\",\"orderId\":\"" + orderId + "\"}"))
                .andExpect(status().isNoContent());
    }

    private String couponStatus(UUID userCouponId) {
        return jdbcTemplate.queryForObject("select status from user_coupons where id = ?", String.class,
                userCouponId);
    }

    private List<String> outboxStatuses(UUID aggregateId, String eventType) {
        return jdbcTemplate.queryForList("select status from outbox_events where aggregate_id = ? "
                + "and event_type = ?", String.class, aggregateId, eventType);
    }

    private int outboxCount(UUID aggregateId, String eventType) {
        Integer count = jdbcTemplate.queryForObject("select count(*) from outbox_events where aggregate_id = ? "
                + "and event_type = ?", Integer.class, aggregateId, eventType);
        return count == null ? 0 : count;
    }

    private int processedEventCount(UUID eventId) {
        Integer count = jdbcTemplate.queryForObject("select count(*) from processed_events "
                + "where consumer_group = ? and event_id = ?", Integer.class, OrderEventListener.GROUP, eventId);
        return count == null ? 0 : count;
    }
}
