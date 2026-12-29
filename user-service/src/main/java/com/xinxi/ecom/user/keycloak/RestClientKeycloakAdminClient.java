package com.xinxi.ecom.user.keycloak;

import com.xinxi.ecom.commons.web.ApiException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.converter.FormHttpMessageConverter;
import org.springframework.http.converter.HttpMessageConversionException;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;

/**
 * Keycloak admin REST API over plain HTTP with Spring {@link RestClient} and Jackson 3.
 *
 * <p>The service account token of the client {@code ecom-backend} is fetched with the client
 * credentials grant and cached until shortly before it expires. Every failure that is not a
 * business answer of Keycloak (connection problem, 5xx, unreadable body) surfaces as 503
 * {@code KEYCLOAK_UNAVAILABLE}; a 409 on user creation means the email is already taken.
 *
 * <p>The service account only holds the realm-management roles {@code manage-users} and
 * {@code view-users}, so the realm role representation cannot be read from
 * {@code /admin/realms/{realm}/roles/{name}} (that needs {@code view-realm}). The role is taken
 * from the role mappings of the user instead, see {@link #assignCustomerRole(UUID)}.
 */
public class RestClientKeycloakAdminClient implements KeycloakAdminClient {

    private static final Logger log = LoggerFactory.getLogger(RestClientKeycloakAdminClient.class);

    private static final String CUSTOMER_ROLE = "customer";
    private static final Duration TOKEN_SAFETY_MARGIN = Duration.ofSeconds(30);

    private final KeycloakAdminProperties properties;
    private final RestClient restClient;
    private final Object tokenLock = new Object();

    private volatile CachedToken cachedToken;

    public RestClientKeycloakAdminClient(KeycloakAdminProperties properties) {
        this(properties, newBuilder(properties).build());
    }

    RestClientKeycloakAdminClient(KeycloakAdminProperties properties, RestClient restClient) {
        this.properties = properties;
        this.restClient = restClient;
    }

    /**
     * Builder with the timeouts and the Jackson 3 plus form message converters this client needs.
     */
    static RestClient.Builder newBuilder(KeycloakAdminProperties properties) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(properties.getConnectTimeout())
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.getReadTimeout());
        return RestClient.builder()
                .baseUrl(baseUrl(properties))
                .requestFactory(requestFactory)
                .messageConverters(List.<HttpMessageConverter<?>>of(
                        new JacksonJsonHttpMessageConverter(),
                        new FormHttpMessageConverter()));
    }

    @Override
    public UUID createUser(KeycloakUser user) {
        String token = accessToken();
        UserRepresentation body = new UserRepresentation(
                user.username(),
                user.email(),
                user.firstName(),
                user.lastName(),
                true,
                true,
                List.of(new CredentialRepresentation("password", user.password(), false)));

        HttpHeaders headers = call("create user", () -> restClient.post()
                .uri("/admin/realms/{realm}/users", properties.getRealm())
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .onStatus(HttpStatusCode::isError, errorHandler("create user", true))
                .toBodilessEntity()
                .getHeaders());
        return parseUserId(headers.getFirst(HttpHeaders.LOCATION));
    }

    /**
     * Makes sure the user has the realm role {@code customer}.
     *
     * <p>{@code customer} is a realm default role, so a user created through the admin API usually
     * already has it and nothing has to be assigned. The role representation is read from the role
     * mappings of the user: the assigned mappings answer the question whether the role is present,
     * and the available mappings carry the representation that has to be posted. Reading
     * {@code /admin/realms/{realm}/roles/customer} instead would need the {@code view-realm} role,
     * which the service account does not hold.
     */
    @Override
    public void assignCustomerRole(UUID userId) {
        String token = accessToken();

        JsonNode assigned = call("read realm role mappings", () -> restClient.get()
                .uri("/admin/realms/{realm}/users/{userId}/role-mappings/realm", properties.getRealm(), userId)
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .onStatus(HttpStatusCode::isError, errorHandler("read realm role mappings", false))
                .body(JsonNode.class));
        if (findRole(assigned, CUSTOMER_ROLE) != null) {
            return;
        }

        JsonNode available = call("read available realm roles", () -> restClient.get()
                .uri("/admin/realms/{realm}/users/{userId}/role-mappings/realm/available",
                        properties.getRealm(), userId)
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .onStatus(HttpStatusCode::isError, errorHandler("read available realm roles", false))
                .body(JsonNode.class));
        JsonNode role = findRole(available, CUSTOMER_ROLE);
        if (role == null) {
            throw keycloakUnavailable("assign role " + CUSTOMER_ROLE,
                    "the role is neither assigned to nor available for user " + userId);
        }

        call("assign role " + CUSTOMER_ROLE, () -> restClient.post()
                .uri("/admin/realms/{realm}/users/{userId}/role-mappings/realm", properties.getRealm(), userId)
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(List.of(role))
                .retrieve()
                .onStatus(HttpStatusCode::isError, errorHandler("assign role " + CUSTOMER_ROLE, false))
                .toBodilessEntity());
    }

    @Override
    public void deleteUser(UUID userId) {
        String token = accessToken();
        call("delete user", () -> restClient.delete()
                .uri("/admin/realms/{realm}/users/{userId}", properties.getRealm(), userId)
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .retrieve()
                .onStatus(HttpStatusCode::isError, errorHandler("delete user", false))
                .toBodilessEntity());
    }

    private String accessToken() {
        CachedToken token = cachedToken;
        if (isUsable(token)) {
            return token.value();
        }
        synchronized (tokenLock) {
            token = cachedToken;
            if (!isUsable(token)) {
                token = requestToken();
                cachedToken = token;
            }
            return token.value();
        }
    }

    private static boolean isUsable(CachedToken token) {
        return token != null && token.expiresAt().isAfter(Instant.now().plus(TOKEN_SAFETY_MARGIN));
    }

    private CachedToken requestToken() {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "client_credentials");
        form.add("client_id", properties.getClientId());
        form.add("client_secret", properties.getClientSecret() == null ? "" : properties.getClientSecret());

        JsonNode body = call("token request", () -> restClient.post()
                .uri("/realms/{realm}/protocol/openid-connect/token", properties.getRealm())
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .accept(MediaType.APPLICATION_JSON)
                .body(form)
                .retrieve()
                .onStatus(HttpStatusCode::isError, errorHandler("token request", false))
                .body(JsonNode.class));
        if (body == null || !body.hasNonNull("access_token")) {
            throw keycloakUnavailable("token request", "no access_token in the response");
        }
        String value = body.path("access_token").asString();
        long expiresInSeconds = body.path("expires_in").asLong(60L);
        return new CachedToken(value, Instant.now().plusSeconds(Math.max(expiresInSeconds, 1L)));
    }

    private RestClient.ResponseSpec.ErrorHandler errorHandler(String operation, boolean emailConflict) {
        return (request, response) -> {
            int status = response.getStatusCode().value();
            if (emailConflict && status == HttpStatus.CONFLICT.value()) {
                throw ApiException.conflict("EMAIL_ALREADY_REGISTERED",
                        "Keycloak already knows this email address");
            }
            throw keycloakUnavailable(operation, "HTTP " + status);
        };
    }

    private <T> T call(String operation, Supplier<T> action) {
        try {
            return action.get();
        } catch (ApiException e) {
            throw e;
        } catch (RestClientException | HttpMessageConversionException e) {
            log.warn("Keycloak call {} failed: {}", operation, e.getMessage());
            throw keycloakUnavailable(operation, e.getMessage());
        }
    }

    /**
     * The role representation with the given name in a role mapping array, or null.
     */
    private static JsonNode findRole(JsonNode roles, String name) {
        if (roles == null || !roles.isArray()) {
            return null;
        }
        for (JsonNode role : roles) {
            if (name.equals(role.path("name").asString())) {
                return role;
            }
        }
        return null;
    }

    private static UUID parseUserId(String location) {
        if (location == null || location.isBlank()) {
            throw keycloakUnavailable("create user", "no Location header in the response");
        }
        String path = location;
        int query = path.indexOf('?');
        if (query >= 0) {
            path = path.substring(0, query);
        }
        while (path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        String segment = path.substring(path.lastIndexOf('/') + 1);
        try {
            return UUID.fromString(segment);
        } catch (IllegalArgumentException e) {
            throw keycloakUnavailable("create user", "unexpected user id " + segment);
        }
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    private static String baseUrl(KeycloakAdminProperties properties) {
        String url = properties.getBaseUrl() == null ? "" : properties.getBaseUrl().trim();
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        return url;
    }

    private static ApiException keycloakUnavailable(String operation, String detail) {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "KEYCLOAK_UNAVAILABLE", "Service unavailable",
                "Keycloak " + operation + " failed: " + detail);
    }

    private record CachedToken(String value, Instant expiresAt) {
    }

    private record CredentialRepresentation(String type, String value, boolean temporary) {
    }

    private record UserRepresentation(
            String username,
            String email,
            String firstName,
            String lastName,
            boolean emailVerified,
            boolean enabled,
            List<CredentialRepresentation> credentials) {
    }
}
