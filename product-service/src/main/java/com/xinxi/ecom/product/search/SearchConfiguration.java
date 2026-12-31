package com.xinxi.ecom.product.search;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

/**
 * Wiring of the Elasticsearch backed index. The integration test disables it with
 * {@code ecom.product.search.enabled=false} and provides an in-memory implementation instead.
 */
@Configuration
public class SearchConfiguration {

    /**
     * Elasticsearch sits on the read path of the storefront: a node that accepts the connection but
     * never answers must not block a request thread for ever, so every call is bounded.
     */
    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);

    static final Duration READ_TIMEOUT = Duration.ofSeconds(2);

    @Bean
    @ConditionalOnProperty(prefix = "ecom.product.search", name = "enabled", havingValue = "true",
            matchIfMissing = true)
    public RestClient elasticsearchRestClient(@Value("${ecom.product.search.url}") String url) {
        return RestClient.builder().baseUrl(url).requestFactory(requestFactory()).build();
    }

    @Bean
    @ConditionalOnProperty(prefix = "ecom.product.search", name = "enabled", havingValue = "true",
            matchIfMissing = true)
    public ProductSearchIndex elasticsearchProductIndex(RestClient elasticsearchRestClient,
            @Value("${ecom.product.search.index}") String index, ObjectMapper objectMapper) {
        return new ElasticsearchProductIndex(elasticsearchRestClient, index, objectMapper);
    }

    static ClientHttpRequestFactory requestFactory() {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient());
        requestFactory.setReadTimeout(READ_TIMEOUT);
        return requestFactory;
    }

    static HttpClient httpClient() {
        return HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build();
    }
}
