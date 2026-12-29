package com.xinxi.ecom.product;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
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
import com.xinxi.ecom.product.catalog.CreateProductRequest;
import com.xinxi.ecom.product.catalog.ProductDetail;
import com.xinxi.ecom.product.catalog.ProductService;
import com.xinxi.ecom.product.image.ImageStorage;
import com.xinxi.ecom.product.search.CatalogEventListener;
import com.xinxi.ecom.product.search.ProductDocument;
import com.xinxi.ecom.product.search.ProductSearchIndex;
import com.xinxi.ecom.product.search.SearchHits;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Whole stack against embedded PostgreSQL and Kafka. Elasticsearch and SeaweedFS are replaced by
 * in-memory implementations of the two ports, so the HTTP contract, persistence, the outbox, the
 * catalogue consumer and the image pipeline are covered without external services.
 */
@SpringBootTest(properties = {
        "ecom.product.search.enabled=false",
        "ecom.product.storage.enabled=false"
})
@AutoConfigureMockMvc
class ProductServiceIT extends AbstractInfraIT {

    private static final UUID CATEGORY_DIGITAL = UUID.fromString("11111111-1111-4111-8111-111111111101");
    private static final UUID PRODUCT_X1 = UUID.fromString("22222222-2222-4222-8222-222222222201");
    private static final UUID PRODUCT_HEADPHONES = UUID.fromString("22222222-2222-4222-8222-222222222202");
    private static final UUID PRODUCT_TSHIRT = UUID.fromString("22222222-2222-4222-8222-222222222203");
    private static final UUID SKU_X1_BLACK = UUID.fromString("33333333-3333-4333-8333-333333333301");
    private static final UUID ADMIN_ID = UUID.fromString("22222222-2222-4222-8222-222222222299");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ProductService productService;

    @Autowired
    private OutboxRelay outboxRelay;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private InMemoryProductIndex searchIndex;

    @Autowired
    private InMemoryImageStorage imageStorage;

    // ---- anonymous catalogue ----

    @Test
    void categoryTreeIsAnonymous() throws Exception {
        mockMvc.perform(get("/api/v1/categories"))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Request-Id"))
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$[?(@.id=='" + CATEGORY_DIGITAL + "')].slug").value("digital"))
                .andExpect(jsonPath("$[0].children").isArray());
    }

    @Test
    void productListIsAnonymousAndPaged() throws Exception {
        mockMvc.perform(get("/api/v1/products?size=2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").isNumber())
                .andExpect(jsonPath("$.items[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$.items[0].categoryName").isString());
    }

    @Test
    void productListSearchesTheIndex() throws Exception {
        mockMvc.perform(get("/api/v1/products").param("q", "A2-STD"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].productId").value(PRODUCT_HEADPHONES.toString()));

        mockMvc.perform(get("/api/v1/products").param("q", "no-such-product-anywhere"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    void searchRequiresEveryTermOfTheQuery() throws Exception {
        // The Chinese word for "size" occurs in the specs of the apparel product only. One of its
        // characters also occurs in the name of the digital category, which must not leak any more.
        mockMvc.perform(get("/api/v1/products").param("q", "\u5c3a\u7801"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].productId").value(PRODUCT_TSHIRT.toString()))
                .andExpect(jsonPath("$.items[?(@.productId=='" + PRODUCT_X1 + "')]").isEmpty())
                .andExpect(jsonPath("$.items[?(@.productId=='" + PRODUCT_HEADPHONES + "')]").isEmpty());
    }

    @Test
    void searchStillMatchesAMultiTermQuery() throws Exception {
        mockMvc.perform(get("/api/v1/products").param("q", "\u65e0\u7ebf\u8033\u673a A2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].productId").value(PRODUCT_HEADPHONES.toString()));
    }

    @Test
    void productListFiltersByCategory() throws Exception {
        mockMvc.perform(get("/api/v1/products").param("categoryId", CATEGORY_DIGITAL.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].categoryId").value(CATEGORY_DIGITAL.toString()));
    }

    @Test
    void productListRejectsAnUnknownSortField() throws Exception {
        mockMvc.perform(get("/api/v1/products?sort=secret,asc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void productDetailIsAnonymous() throws Exception {
        mockMvc.perform(get("/api/v1/products/{productId}", PRODUCT_X1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productId").value(PRODUCT_X1.toString()))
                .andExpect(jsonPath("$.categoryName").isString())
                .andExpect(jsonPath("$.skus.length()").value(2))
                .andExpect(jsonPath("$.skus[0].specs").isMap())
                .andExpect(jsonPath("$.images").isArray());
    }

    @Test
    void unknownProductIsNotFound() throws Exception {
        mockMvc.perform(get("/api/v1/products/{productId}", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"));
    }

    @Test
    void malformedProductIdIsAValidationError() throws Exception {
        mockMvc.perform(get("/api/v1/products/not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void summariesOmitUnknownSkus() throws Exception {
        String body = "{\"skuIds\":[\"" + SKU_X1_BLACK + "\",\"" + UUID.randomUUID() + "\"]}";

        mockMvc.perform(post("/api/v1/products/summaries").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].skuId").value(SKU_X1_BLACK.toString()))
                .andExpect(jsonPath("$[0].productTitle").isString())
                .andExpect(jsonPath("$[0].productStatus").value("ACTIVE"))
                .andExpect(jsonPath("$[0].skuStatus").value("ACTIVE"))
                .andExpect(jsonPath("$[0].specs").isMap());
    }

    @Test
    void summariesRejectAnEmptyList() throws Exception {
        mockMvc.perform(post("/api/v1/products/summaries")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"skuIds\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    // ---- administration ----

    @Test
    void adminEndpointsNeedAnAdminToken() throws Exception {
        mockMvc.perform(get("/api/v1/admin/products"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        mockMvc.perform(get("/api/v1/admin/products").with(JwtTestSupport.customer(ADMIN_ID)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(get("/api/v1/admin/products").with(JwtTestSupport.admin(ADMIN_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray());
    }

    @Test
    void createProductCreatesADraftWithItsSkus() throws Exception {
        String skuCode = "IT-" + UUID.randomUUID().toString().substring(0, 8);
        String body = """
                {"title":"Integration product","subtitle":"sub","description":"desc",
                 "categoryId":"%s","skus":[{"skuCode":"%s","specs":{"color":"green"}}]}
                """.formatted(CATEGORY_DIGITAL, skuCode);

        mockMvc.perform(post("/api/v1/admin/products")
                        .with(JwtTestSupport.admin(ADMIN_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.title").value("Integration product"))
                .andExpect(jsonPath("$.skus.length()").value(1))
                .andExpect(jsonPath("$.skus[0].skuCode").value(skuCode))
                .andExpect(jsonPath("$.skus[0].specs.color").value("green"));
    }

    @Test
    void createProductRejectsADuplicateSkuCode() throws Exception {
        String body = """
                {"title":"Duplicate","categoryId":"%s","skus":[{"skuCode":"X1-BLK-256","specs":{}}]}
                """.formatted(CATEGORY_DIGITAL);

        mockMvc.perform(post("/api/v1/admin/products")
                        .with(JwtTestSupport.admin(ADMIN_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_SKU_CODE"));
    }

    @Test
    void createProductRejectsAnUnknownCategory() throws Exception {
        String body = """
                {"title":"Unknown category","categoryId":"%s",
                 "skus":[{"skuCode":"IT-%s","specs":{}}]}
                """.formatted(UUID.randomUUID(), UUID.randomUUID().toString().substring(0, 8));

        mockMvc.perform(post("/api/v1/admin/products")
                        .with(JwtTestSupport.admin(ADMIN_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CATEGORY_NOT_FOUND"));
    }

    @Test
    void createProductRejectsAMissingTitle() throws Exception {
        String body = """
                {"categoryId":"%s","skus":[{"skuCode":"IT-%s","specs":{}}]}
                """.formatted(CATEGORY_DIGITAL, UUID.randomUUID().toString().substring(0, 8));

        mockMvc.perform(post("/api/v1/admin/products")
                        .with(JwtTestSupport.admin(ADMIN_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("title"));
    }

    @Test
    void updateProductChangesTheFields() throws Exception {
        ProductDetail created = createProduct("IT-" + UUID.randomUUID().toString().substring(0, 8));
        String body = """
                {"title":"Renamed","subtitle":"new sub","description":"new desc","categoryId":"%s"}
                """.formatted(CATEGORY_DIGITAL);

        mockMvc.perform(put("/api/v1/admin/products/{productId}", created.productId())
                        .with(JwtTestSupport.admin(ADMIN_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Renamed"))
                .andExpect(jsonPath("$.subtitle").value("new sub"))
                .andExpect(jsonPath("$.skus.length()").value(1));
    }

    @Test
    void activationNeedsAnActiveSku() throws Exception {
        ProductDetail created = createProduct("IT-" + UUID.randomUUID().toString().substring(0, 8));
        UUID skuId = created.skus().get(0).skuId();
        String disable = "{\"skuCode\":\"" + created.skus().get(0).skuCode() + "\",\"specs\":{},\"status\":\"DISABLED\"}";

        mockMvc.perform(put("/api/v1/admin/skus/{skuId}", skuId)
                        .with(JwtTestSupport.admin(ADMIN_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(disable))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISABLED"));

        mockMvc.perform(patch("/api/v1/admin/products/{productId}/status", created.productId())
                        .with(JwtTestSupport.admin(ADMIN_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_NOT_ACTIVATABLE"));

        String enable = "{\"skuCode\":\"" + created.skus().get(0).skuCode() + "\",\"specs\":{},\"status\":\"ACTIVE\"}";
        mockMvc.perform(put("/api/v1/admin/skus/{skuId}", skuId)
                        .with(JwtTestSupport.admin(ADMIN_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(enable))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/v1/admin/products/{productId}/status", created.productId())
                        .with(JwtTestSupport.admin(ADMIN_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    void onlyDraftProductsCanBeDeleted() throws Exception {
        ProductDetail created = createProduct("IT-" + UUID.randomUUID().toString().substring(0, 8));

        mockMvc.perform(delete("/api/v1/admin/products/{productId}", PRODUCT_X1)
                        .with(JwtTestSupport.admin(ADMIN_ID)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_NOT_DELETABLE"));

        mockMvc.perform(delete("/api/v1/admin/products/{productId}", created.productId())
                        .with(JwtTestSupport.admin(ADMIN_ID)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/admin/products/{productId}", created.productId())
                        .with(JwtTestSupport.admin(ADMIN_ID)))
                .andExpect(status().isNotFound());
    }

    @Test
    void skuCanBeAddedToAProduct() throws Exception {
        ProductDetail created = createProduct("IT-" + UUID.randomUUID().toString().substring(0, 8));
        String skuCode = "IT-" + UUID.randomUUID().toString().substring(0, 8);
        String body = "{\"skuCode\":\"" + skuCode + "\",\"specs\":{\"size\":\"XL\"}}";

        mockMvc.perform(post("/api/v1/admin/products/{productId}/skus", created.productId())
                        .with(JwtTestSupport.admin(ADMIN_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.skuCode").value(skuCode))
                .andExpect(jsonPath("$.specs.size").value("XL"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    void unknownSkuIsNotFound() throws Exception {
        mockMvc.perform(put("/api/v1/admin/skus/{skuId}", UUID.randomUUID())
                        .with(JwtTestSupport.admin(ADMIN_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"skuCode\":\"X\",\"specs\":{},\"status\":\"ACTIVE\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SKU_NOT_FOUND"));
    }

    @Test
    void categoriesCanBeCreatedUpdatedAndDeleted() throws Exception {
        String slug = "it-" + UUID.randomUUID().toString().substring(0, 8);
        String create = "{\"name\":\"Integration\",\"slug\":\"" + slug + "\",\"sortOrder\":5}";

        String response = mockMvc.perform(post("/api/v1/admin/categories")
                        .with(JwtTestSupport.admin(ADMIN_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(create))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.slug").value(slug))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andReturn().getResponse().getContentAsString();
        String categoryId = response.substring(response.indexOf("\"id\":\"") + 6, response.indexOf("\"id\":\"") + 42);

        mockMvc.perform(put("/api/v1/admin/categories/{categoryId}", categoryId)
                        .with(JwtTestSupport.admin(ADMIN_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Renamed\",\"slug\":\"" + slug + "\",\"status\":\"HIDDEN\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Renamed"))
                .andExpect(jsonPath("$.status").value("HIDDEN"));

        mockMvc.perform(delete("/api/v1/admin/categories/{categoryId}", CATEGORY_DIGITAL)
                        .with(JwtTestSupport.admin(ADMIN_ID)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CATEGORY_NOT_EMPTY"));

        mockMvc.perform(delete("/api/v1/admin/categories/{categoryId}", categoryId)
                        .with(JwtTestSupport.admin(ADMIN_ID)))
                .andExpect(status().isNoContent());
    }

    // ---- images ----

    @Test
    void uploadWritesTheThreeVariants() throws Exception {
        ProductDetail created = createProduct("IT-" + UUID.randomUUID().toString().substring(0, 8));
        int before = imageStorage.objects().size();

        String response = mockMvc.perform(multipart("/api/v1/admin/products/{productId}/images", created.productId())
                        .file(new MockMultipartFile("files", "photo.png", "image/png", png(900, 600)))
                        .param("role", "MAIN")
                        .with(JwtTestSupport.admin(ADMIN_ID)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$[0].role").value("MAIN"))
                .andExpect(jsonPath("$[0].contentType").value("image/png"))
                .andExpect(jsonPath("$[0].width").value(900))
                .andExpect(jsonPath("$[0].height").value(600))
                .andReturn().getResponse().getContentAsString();

        assertThat(imageStorage.objects()).hasSize(before + 3);
        String baseKey = response.substring(response.indexOf("/media/") + 7, response.indexOf("/list.jpg"));
        assertThat(imageStorage.objects()).containsKeys(baseKey + "/orig.png", baseKey + "/list.jpg",
                baseKey + "/thumb.jpg");

        ProductDetail reloaded = productService.getAdmin(created.productId());
        assertThat(reloaded.images()).hasSize(1);
        assertThat(reloaded.images().get(0).url()).endsWith("/list.jpg");
    }

    @Test
    void uploadRejectsAFileThatIsNotAnImage() throws Exception {
        ProductDetail created = createProduct("IT-" + UUID.randomUUID().toString().substring(0, 8));

        mockMvc.perform(multipart("/api/v1/admin/products/{productId}/images", created.productId())
                        .file(new MockMultipartFile("files", "note.txt", "text/plain",
                                "not an image at all".getBytes(StandardCharsets.UTF_8)))
                        .with(JwtTestSupport.admin(ADMIN_ID)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_IMAGE"));
    }

    @Test
    void uploadRejectsAnUnknownProduct() throws Exception {
        mockMvc.perform(multipart("/api/v1/admin/products/{productId}/images", UUID.randomUUID())
                        .file(new MockMultipartFile("files", "photo.png", "image/png", png(10, 10)))
                        .with(JwtTestSupport.admin(ADMIN_ID)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"));
    }

    @Test
    void deleteImageRemovesTheRowAndClearsTheMainImage() throws Exception {
        ProductDetail created = createProduct("IT-" + UUID.randomUUID().toString().substring(0, 8));
        String response = mockMvc.perform(multipart("/api/v1/admin/products/{productId}/images", created.productId())
                        .file(new MockMultipartFile("files", "photo.png", "image/png", png(200, 200)))
                        .param("role", "MAIN")
                        .with(JwtTestSupport.admin(ADMIN_ID)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String imageId = response.substring(response.indexOf("\"imageId\":\"") + 11,
                response.indexOf("\"imageId\":\"") + 47);

        mockMvc.perform(delete("/api/v1/admin/product-images/{imageId}", imageId)
                        .with(JwtTestSupport.admin(ADMIN_ID)))
                .andExpect(status().isNoContent());

        assertThat(productService.getAdmin(created.productId()).images()).isEmpty();

        mockMvc.perform(delete("/api/v1/admin/product-images/{imageId}", imageId)
                        .with(JwtTestSupport.admin(ADMIN_ID)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("IMAGE_NOT_FOUND"));
    }

    // ---- events ----

    @Test
    void catalogueEventsArePublishedAndIndexed() {
        ProductDetail created = createProduct("IT-" + UUID.randomUUID().toString().substring(0, 8));

        outboxRelay.relay();

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            String status = jdbcTemplate.queryForObject("""
                    select status from outbox_events
                    where aggregate_id = ? and event_type = 'product.created'
                    """, String.class, created.productId());
            assertThat(status).isEqualTo("SENT");
        });
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(searchIndex.documents()).containsKey(created.productId()));
    }

    @Test
    void listenerProcessesAnEventOnlyOnce() throws Exception {
        UUID eventId = UUID.randomUUID();
        String envelope = EventJson.toJson(new EventEnvelope<>(eventId, EventTypes.PRODUCT_UPDATED, Instant.now(),
                PRODUCT_X1, 1, null,
                new Events.ProductChanged(PRODUCT_X1, "Smartphone X1", null, CATEGORY_DIGITAL, "Digital", "ACTIVE",
                        null, List.of(), Instant.now())));

        kafkaTemplate.send(Topics.CATALOG, PRODUCT_X1.toString(), envelope).get();
        kafkaTemplate.send(Topics.CATALOG, PRODUCT_X1.toString(), envelope).get();

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            Integer count = jdbcTemplate.queryForObject("""
                    select count(*) from processed_events
                    where consumer_group = ? and event_id = ?
                    """, Integer.class, CatalogEventListener.GROUP, eventId);
            assertThat(count).isEqualTo(1);
        });
    }

    @Test
    void flywayCreatesTheSchemaAndSeedsTheCatalogue() {
        Integer tables = jdbcTemplate.queryForObject("""
                select count(*) from information_schema.tables
                where table_schema = 'public'
                  and table_name in ('categories', 'products', 'skus', 'product_images', 'outbox_events',
                                     'processed_events')
                """, Integer.class);
        assertThat(tables).isEqualTo(6);

        assertThat(productService.getPublic(PRODUCT_X1).skus()).hasSize(2);
        assertThat(searchIndex.documents()).containsKey(PRODUCT_X1);

        // V3__localize_demo_names.sql replaced the ASCII display names of V2 by the Chinese values of
        // ecom-contracts/demo-data.md; identifiers, slugs and SKU codes are unchanged.
        String title = jdbcTemplate.queryForObject("select title from products where id = ?", String.class,
                PRODUCT_X1);
        String categoryName = jdbcTemplate.queryForObject("select name from categories where id = ?", String.class,
                CATEGORY_DIGITAL);
        String specs = jdbcTemplate.queryForObject("select specs from skus where id = ?", String.class,
                SKU_X1_BLACK);
        assertThat(title).isNotBlank().isNotEqualTo("Smartphone X1");
        assertThat(categoryName).isNotBlank().isNotEqualTo("Digital");
        assertThat(specs).contains("256G").doesNotContain("color");
        assertThat(jdbcTemplate.queryForObject("select slug from categories where id = ?", String.class,
                CATEGORY_DIGITAL)).isEqualTo("digital");
        assertThat(jdbcTemplate.queryForObject("select sku_code from skus where id = ?", String.class,
                SKU_X1_BLACK)).isEqualTo("X1-BLK-256");
    }

    // ---- helpers ----

    private ProductDetail createProduct(String skuCode) {
        return productService.create(new CreateProductRequest("Integration " + skuCode, null, null, CATEGORY_DIGITAL,
                List.of(new CreateProductRequest.NewSku(skuCode, Map.of("color", "green")))));
    }

    private static byte[] png(int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(Color.GREEN);
        graphics.fillRect(0, 0, width, height);
        graphics.dispose();
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        ImageIO.write(image, "png", buffer);
        return buffer.toByteArray();
    }

    @TestConfiguration
    static class Fakes {

        @Bean
        InMemoryProductIndex inMemoryProductIndex() {
            return new InMemoryProductIndex();
        }

        @Bean
        InMemoryImageStorage inMemoryImageStorage() {
            return new InMemoryImageStorage();
        }
    }

    /**
     * In-memory stand-in for the Elasticsearch index: it keeps the documents and answers the same
     * filtered and sorted queries.
     */
    static class InMemoryProductIndex implements ProductSearchIndex {

        private final Map<UUID, ProductDocument> documents = new ConcurrentHashMap<>();

        Map<UUID, ProductDocument> documents() {
            return documents;
        }

        @Override
        public void ensureIndex() {
            // nothing to create
        }

        @Override
        public long count() {
            return documents.size();
        }

        @Override
        public void save(ProductDocument document) {
            documents.put(document.productId(), document);
        }

        @Override
        public void delete(UUID productId) {
            documents.remove(productId);
        }

        @Override
        public SearchHits search(String query, UUID categoryId, String status, int page, int size, Sort sort) {
            List<ProductDocument> matches = new ArrayList<>(documents.values().stream()
                    .filter(document -> status == null || status.equals(document.status()))
                    .filter(document -> categoryId == null || categoryId.equals(document.categoryId()))
                    .filter(document -> matches(document, query))
                    .toList());
            matches.sort(comparator(sort));
            int from = Math.min(page * size, matches.size());
            int to = Math.min(from + size, matches.size());
            return new SearchHits(matches.size(),
                    matches.subList(from, to).stream().map(ProductDocument::productId).toList());
        }

        /**
         * Mirrors the Elasticsearch query of the service: every term of the query has to occur in
         * the same field, or the query has to be an exact SKU code.
         */
        private static boolean matches(ProductDocument document, String query) {
            if (query == null || query.isBlank()) {
                return true;
            }
            String trimmed = query.trim();
            for (String skuCode : document.skuCodes()) {
                if (skuCode != null && skuCode.equalsIgnoreCase(trimmed)) {
                    return true;
                }
            }
            List<String> queryTokens = tokens(trimmed);
            if (queryTokens.isEmpty()) {
                return true;
            }
            return matchesField(document.title(), queryTokens)
                    || matchesField(document.subtitle(), queryTokens)
                    || matchesField(document.description(), queryTokens)
                    || matchesField(document.categoryName(), queryTokens)
                    || matchesField(document.skuSpecsText(), queryTokens);
        }

        private static boolean matchesField(String field, List<String> queryTokens) {
            return field != null && tokens(field).containsAll(queryTokens);
        }

        /**
         * Approximates the standard analyzer: a CJK character becomes its own token and a word of
         * letters or digits is lowercased.
         */
        private static List<String> tokens(String text) {
            List<String> tokens = new ArrayList<>();
            if (text == null) {
                return tokens;
            }
            StringBuilder word = new StringBuilder();
            for (int index = 0; index < text.length(); index++) {
                char character = text.charAt(index);
                Character.UnicodeScript script = Character.UnicodeScript.of(character);
                if (script == Character.UnicodeScript.HAN || script == Character.UnicodeScript.HIRAGANA
                        || script == Character.UnicodeScript.KATAKANA || script == Character.UnicodeScript.HANGUL) {
                    flush(word, tokens);
                    tokens.add(String.valueOf(character));
                } else if (Character.isLetterOrDigit(character)) {
                    word.append(Character.toLowerCase(character));
                } else {
                    flush(word, tokens);
                }
            }
            flush(word, tokens);
            return tokens;
        }

        private static void flush(StringBuilder word, List<String> tokens) {
            if (word.length() > 0) {
                tokens.add(word.toString());
                word.setLength(0);
            }
        }

        private static Comparator<ProductDocument> comparator(Sort sort) {
            if (sort == null || sort.isUnsorted()) {
                return Comparator.comparing(ProductDocument::createdAt).reversed();
            }
            Sort.Order order = sort.iterator().next();
            Comparator<ProductDocument> comparator = switch (order.getProperty()) {
                case "title" -> Comparator.comparing(document -> String.valueOf(document.title()));
                case "status" -> Comparator.comparing(document -> String.valueOf(document.status()));
                default -> Comparator.comparing(ProductDocument::createdAt);
            };
            return order.getDirection() == Sort.Direction.DESC ? comparator.reversed() : comparator;
        }
    }

    /**
     * In-memory stand-in for the SeaweedFS bucket.
     */
    static class InMemoryImageStorage implements ImageStorage {

        private final Map<String, byte[]> objects = new ConcurrentHashMap<>();

        Map<String, byte[]> objects() {
            return objects;
        }

        @Override
        public void put(String key, byte[] content, String contentType) {
            objects.put(key, content);
        }
    }
}
