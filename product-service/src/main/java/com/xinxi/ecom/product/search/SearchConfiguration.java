package com.xinxi.ecom.product.search;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

/**
 * Wiring of the Elasticsearch backed index. The integration test disables it with
 * {@code ecom.product.search.enabled=false} and provides an in-memory implementation instead.
 */
@Configuration
public class SearchConfiguration {

    @Bean
    @ConditionalOnProperty(prefix = "ecom.product.search", name = "enabled", havingValue = "true",
            matchIfMissing = true)
    public RestClient elasticsearchRestClient(@Value("${ecom.product.search.url}") String url) {
        return RestClient.builder().baseUrl(url).build();
    }

    @Bean
    @ConditionalOnProperty(prefix = "ecom.product.search", name = "enabled", havingValue = "true",
            matchIfMissing = true)
    public ProductSearchIndex elasticsearchProductIndex(RestClient elasticsearchRestClient,
            @Value("${ecom.product.search.index}") String index, ObjectMapper objectMapper) {
        return new ElasticsearchProductIndex(elasticsearchRestClient, index, objectMapper);
    }
}
