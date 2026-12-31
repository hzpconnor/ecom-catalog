package com.xinxi.ecom.product.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.xinxi.ecom.commons.web.ApiException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

class ElasticsearchProductIndexTest {

    private static final String BASE = "http://localhost:9200";

    private MockRestServiceServer server;
    private ElasticsearchProductIndex index;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        server = MockRestServiceServer.bindTo(builder).build();
        index = new ElasticsearchProductIndex(builder.build(), "ecom-products", JsonMapper.builder().build());
    }

    @Test
    void ensureIndexCreatesTheIndexWhenItIsMissing() {
        server.expect(requestTo(BASE + "/ecom-products")).andExpect(method(HttpMethod.HEAD))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        server.expect(requestTo(BASE + "/ecom-products")).andExpect(method(HttpMethod.PUT))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        index.ensureIndex();

        server.verify();
    }

    @Test
    void ensureIndexKeepsAnExistingIndex() {
        server.expect(requestTo(BASE + "/ecom-products")).andExpect(method(HttpMethod.HEAD))
                .andRespond(withSuccess());

        index.ensureIndex();

        server.verify();
    }

    @Test
    void searchParsesTheHits() {
        UUID productId = UUID.randomUUID();
        server.expect(requestTo(BASE + "/ecom-products/_search")).andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("""
                        {"hits":{"total":{"value":1},"hits":[{"_id":"%s","_score":1.0}]}}
                        """.formatted(productId), MediaType.APPLICATION_JSON));

        SearchHits hits = index.search("phone", null, "ACTIVE", 0, 20, null);

        assertThat(hits.total()).isEqualTo(1);
        assertThat(hits.productIds()).containsExactly(productId);
        server.verify();
    }

    @Test
    void searchRequiresEveryTermAndKeepsTheExactSkuCode() {
        server.expect(requestTo(BASE + "/ecom-products/_search"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().string(containsString("\"operator\":\"and\"")))
                .andExpect(content().string(containsString("\"minimum_should_match\":1")))
                .andExpect(content().string(containsString("\"skuCodes\"")))
                .andExpect(content().string(containsString("\"case_insensitive\":true")))
                .andRespond(withSuccess("{\"hits\":{\"total\":{\"value\":0},\"hits\":[]}}",
                        MediaType.APPLICATION_JSON));

        index.search("phone", null, "ACTIVE", 0, 20, null);

        server.verify();
    }

    @Test
    void searchOrdersByRelevanceWhenTheCallerSuppliedNoSort() {
        server.expect(requestTo(BASE + "/ecom-products/_search"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().string(containsString("\"_score\":\"desc\"")))
                .andExpect(content().string(containsString("\"productId\":\"asc\"")))
                .andExpect(content().string(not(containsString("createdAt"))))
                .andRespond(withSuccess("{\"hits\":{\"total\":{\"value\":0},\"hits\":[]}}",
                        MediaType.APPLICATION_JSON));

        index.search("phone", null, "ACTIVE", 0, 20, Sort.unsorted());

        server.verify();
    }

    @Test
    void searchKeepsAnExplicitSortInsteadOfTheRelevance() {
        server.expect(requestTo(BASE + "/ecom-products/_search"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().string(containsString("\"createdAt\":\"desc\"")))
                .andExpect(content().string(not(containsString("_score"))))
                .andRespond(withSuccess("{\"hits\":{\"total\":{\"value\":0},\"hits\":[]}}",
                        MediaType.APPLICATION_JSON));

        index.search("phone", null, "ACTIVE", 0, 20, Sort.by(Sort.Direction.DESC, "createdAt"));

        server.verify();
    }

    @Test
    void saveSendsTheDocument() {
        UUID productId = UUID.randomUUID();
        server.expect(requestTo(BASE + "/ecom-products/_doc/" + productId + "?refresh=true"))
                .andExpect(method(HttpMethod.PUT))
                .andRespond(withSuccess("{\"result\":\"created\"}", MediaType.APPLICATION_JSON));

        index.save(new ProductDocument(productId, "Phone", "sub", "desc", UUID.randomUUID(), "Digital", "ACTIVE",
                null, List.of(), List.of("X1"), "color black", List.of("ACTIVE"), Instant.now(), Instant.now()));

        server.verify();
    }

    @Test
    void deleteIgnoresAMissingDocument() {
        UUID productId = UUID.randomUUID();
        server.expect(requestTo(BASE + "/ecom-products/_doc/" + productId + "?refresh=true"))
                .andExpect(method(HttpMethod.DELETE))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        index.delete(productId);

        server.verify();
    }

    @Test
    void searchFailsWithTheDocumentedCodeWhenElasticsearchIsDown() {
        server.expect(requestTo(BASE + "/ecom-products/_search")).andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThatThrownBy(() -> index.search("phone", null, null, 0, 20, Sort.by("createdAt").descending()))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> {
                    ApiException exception = (ApiException) thrown;
                    assertThat(exception.code()).isEqualTo("SEARCH_UNAVAILABLE");
                    assertThat(exception.status().value()).isEqualTo(503);
                });
    }
}
