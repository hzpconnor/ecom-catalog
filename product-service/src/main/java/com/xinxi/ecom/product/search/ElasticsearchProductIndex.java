package com.xinxi.ecom.product.search;

import com.xinxi.ecom.commons.web.ApiException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Elasticsearch index over plain HTTP, no Spring Data Elasticsearch (topology.md).
 */
public class ElasticsearchProductIndex implements ProductSearchIndex {

    private static final Logger log = LoggerFactory.getLogger(ElasticsearchProductIndex.class);

    private static final String MAPPING = """
            {
              "mappings": {
                "properties": {
                  "productId": { "type": "keyword" },
                  "title": { "type": "text", "fields": { "keyword": { "type": "keyword" } } },
                  "subtitle": { "type": "text" },
                  "description": { "type": "text" },
                  "categoryId": { "type": "keyword" },
                  "categoryName": { "type": "text", "fields": { "keyword": { "type": "keyword" } } },
                  "status": { "type": "keyword" },
                  "mainImageKey": { "type": "keyword" },
                  "skuIds": { "type": "keyword" },
                  "skuCodes": { "type": "keyword" },
                  "skuSpecsText": { "type": "text" },
                  "skuStatuses": { "type": "keyword" },
                  "createdAt": { "type": "date" },
                  "updatedAt": { "type": "date" }
                }
              }
            }
            """;

    private static final List<String> QUERY_FIELDS =
            List.of("title^3", "subtitle^2", "description", "categoryName", "skuCodes", "skuSpecsText");

    private final RestClient restClient;
    private final String index;
    private final ObjectMapper objectMapper;

    public ElasticsearchProductIndex(RestClient restClient, String index, ObjectMapper objectMapper) {
        this.restClient = restClient;
        this.index = index;
        this.objectMapper = objectMapper;
    }

    @Override
    public void ensureIndex() {
        boolean exists = Boolean.TRUE.equals(restClient.head()
                .uri("/{index}", index)
                .exchange((request, response) -> response.getStatusCode().is2xxSuccessful()));
        if (exists) {
            return;
        }
        Integer status = restClient.put()
                .uri("/{index}", index)
                .contentType(MediaType.APPLICATION_JSON)
                .body(MAPPING)
                .exchange((request, response) -> response.getStatusCode().value());
        if (status == null || status >= 300) {
            // Another instance may have created the index in the meantime; that is not an error.
            boolean created = Boolean.TRUE.equals(restClient.head()
                    .uri("/{index}", index)
                    .exchange((request, response) -> response.getStatusCode().is2xxSuccessful()));
            if (!created) {
                throw unavailable("Index " + index + " could not be created");
            }
        }
        log.info("Created Elasticsearch index {}", index);
    }

    private Boolean requireSuccess(org.springframework.http.client.ClientHttpResponse response, String operation)
            throws IOException {
        if (response.getStatusCode().isError()) {
            throw unavailable(operation + " failed with status " + response.getStatusCode());
        }
        return Boolean.TRUE;
    }

    @Override
    public long count() {
        String body = restClient.get()
                .uri("/{index}/_count", index)
                .exchange((request, response) -> readBody(response, "count"));
        try {
            return objectMapper.readTree(body).path("count").asLong(0L);
        } catch (RuntimeException e) {
            throw unavailable("Elasticsearch count response could not be read");
        }
    }

    @Override
    public void save(ProductDocument document) {
        restClient.put()
                .uri("/{index}/_doc/{id}?refresh=true", index, document.productId())
                .contentType(MediaType.APPLICATION_JSON)
                .body(document)
                .exchange((request, response) -> requireSuccess(response,
                        "Indexing document " + document.productId()));
    }

    @Override
    public void delete(UUID productId) {
        restClient.delete()
                .uri("/{index}/_doc/{id}?refresh=true", index, productId)
                .exchange((request, response) -> {
                    if (response.getStatusCode().value() == 404) {
                        return Boolean.TRUE;
                    }
                    return requireSuccess(response, "Deleting document " + productId);
                });
    }

    @Override
    public SearchHits search(String query, UUID categoryId, String status, int page, int size, Sort sort) {
        Map<String, Object> bool = new LinkedHashMap<>();
        List<Object> filter = new ArrayList<>();
        boolean hasQuery = query != null && !query.isBlank();
        if (hasQuery) {
            List<Object> should = new ArrayList<>();
            Map<String, Object> multiMatch = new LinkedHashMap<>();
            multiMatch.put("query", query);
            multiMatch.put("fields", QUERY_FIELDS);
            // Every term of the query has to occur in the same field. The standard analyzer splits
            // CJK into single characters and the default OR therefore matched an unrelated product
            // as soon as it shared one character, for example the Chinese word for "size" against
            // the category whose name contains one of its characters.
            multiMatch.put("operator", "and");
            should.add(Map.of("multi_match", multiMatch));

            // An exact SKU code must keep matching, whatever the analyzer makes of it.
            Map<String, Object> skuCode = new LinkedHashMap<>();
            skuCode.put("value", query);
            skuCode.put("case_insensitive", true);
            should.add(Map.of("term", Map.of("skuCodes", skuCode)));

            bool.put("should", should);
            bool.put("minimum_should_match", 1);
        }
        if (status != null && !status.isBlank()) {
            filter.add(Map.of("term", Map.of("status", status)));
        }
        if (categoryId != null) {
            filter.add(Map.of("term", Map.of("categoryId", categoryId.toString())));
        }
        bool.put("filter", filter);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("from", page * size);
        body.put("size", size);
        body.put("query", Map.of("bool", bool));
        body.put("sort", sortClause(hasQuery, sort));

        String response = restClient.post()
                .uri("/{index}/_search", index)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .exchange((request, httpResponse) -> readBody(httpResponse, "search"));
        try {
            JsonNode root = objectMapper.readTree(response);
            long total = root.path("hits").path("total").path("value").asLong(0L);
            List<UUID> ids = new ArrayList<>();
            for (JsonNode hit : root.path("hits").path("hits")) {
                ids.add(UUID.fromString(hit.path("_id").asString()));
            }
            return new SearchHits(total, ids);
        } catch (RuntimeException e) {
            throw unavailable("Elasticsearch search response could not be read");
        }
    }

    private List<Object> sortClause(boolean hasQuery, Sort sort) {
        List<Object> clauses = new ArrayList<>();
        if (sort == null || sort.isUnsorted()) {
            if (hasQuery) {
                clauses.add(Map.of("_score", "desc"));
            }
            clauses.add(Map.of("productId", "asc"));
            return clauses;
        }
        for (Sort.Order order : sort) {
            String field = switch (order.getProperty()) {
                case "title" -> "title.keyword";
                case "createdAt", "status", "categoryId" -> order.getProperty();
                default -> "productId";
            };
            clauses.add(Map.of(field, order.getDirection() == Sort.Direction.DESC ? "desc" : "asc"));
        }
        clauses.add(Map.of("productId", "asc"));
        return clauses;
    }

    private String readBody(org.springframework.http.client.ClientHttpResponse response, String operation)
            throws IOException {
        requireSuccess(response, operation);
        InputStream body = response.getBody();
        if (body == null) {
            throw unavailable("Elasticsearch returned an empty response");
        }
        try (InputStream stream = body) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw unavailable("Elasticsearch response could not be read");
        }
    }

    private static ApiException unavailable(String detail) {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SEARCH_UNAVAILABLE", "Search unavailable", detail);
    }
}
