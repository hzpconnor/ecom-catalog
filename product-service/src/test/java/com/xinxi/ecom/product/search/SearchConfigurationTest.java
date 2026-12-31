package com.xinxi.ecom.product.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.ServerSocket;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

/**
 * The Elasticsearch client of the service is bounded: without a timeout a node that accepts the
 * connection and never answers would block the request thread for ever.
 */
class SearchConfigurationTest {

    @Test
    void theClientConnectsWithATimeout() {
        assertThat(SearchConfiguration.httpClient().connectTimeout()).contains(Duration.ofSeconds(2));
    }

    @Test
    void aNodeThatNeverAnswersEndsWithTheReadTimeout() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            RestClient client = new SearchConfiguration()
                    .elasticsearchRestClient("http://localhost:" + socket.getLocalPort());
            ExecutorService caller = Executors.newSingleThreadExecutor();
            try {
                Future<?> request = caller.submit(() -> client.get()
                        .uri("/ecom-products/_count")
                        .exchange((httpRequest, response) -> response.getStatusCode().value()));

                assertThatThrownBy(() -> request.get(30, TimeUnit.SECONDS))
                        .hasRootCauseInstanceOf(HttpTimeoutException.class);
            } finally {
                caller.shutdownNow();
            }
        }
    }
}
