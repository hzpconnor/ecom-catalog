package com.xinxi.ecom.user.keycloak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withCreatedEntity;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withRequestConflict;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.xinxi.ecom.commons.web.ApiException;
import java.io.IOException;
import java.net.URI;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.response.MockRestResponseCreators;
import org.springframework.web.client.RestClient;

/**
 * Keycloak admin calls against a mocked HTTP layer: request shape, token caching and the mapping of
 * Keycloak answers to the error codes of the contract.
 */
class RestClientKeycloakAdminClientTest {

    private static final String BASE_URL = "http://keycloak.test";
    private static final String TOKEN_URL = BASE_URL + "/realms/ecom/protocol/openid-connect/token";
    private static final String USERS_URL = BASE_URL + "/admin/realms/ecom/users";
    private static final String TOKEN_JSON = "{\"access_token\":\"token-1\",\"expires_in\":300}";
    private static final String DEFAULT_ROLES =
            "{\"id\":\"default-role-id\",\"name\":\"default-roles-ecom\"}";
    private static final String CUSTOMER_ROLE =
            "{\"id\":\"customer-role-id\",\"name\":\"customer\"}";

    private KeycloakAdminProperties properties;
    private MockRestServiceServer server;
    private RestClientKeycloakAdminClient client;

    @BeforeEach
    void setUp() {
        properties = new KeycloakAdminProperties();
        properties.setBaseUrl(BASE_URL + "/");
        properties.setRealm("ecom");
        properties.setClientId("ecom-backend");
        properties.setClientSecret("s3cret");

        RestClient.Builder builder = RestClientKeycloakAdminClient.newBuilder(properties);
        server = MockRestServiceServer.bindTo(builder).build();
        client = new RestClientKeycloakAdminClient(properties, builder.build());
    }

    @Test
    void createUserSendsTheProfileAndReturnsTheIdOfTheLocationHeader() {
        UUID userId = UUID.randomUUID();
        expectToken();
        server.expect(requestTo(USERS_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer token-1"))
                .andExpect(jsonPath("$.username").value("ada@example.com"))
                .andExpect(jsonPath("$.email").value("ada@example.com"))
                .andExpect(jsonPath("$.firstName").value("Ada"))
                .andExpect(jsonPath("$.lastName").value("Lovelace King"))
                .andExpect(jsonPath("$.emailVerified").value(true))
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.credentials[0].type").value("password"))
                .andExpect(jsonPath("$.credentials[0].value").value("Secret1234"))
                .andExpect(jsonPath("$.credentials[0].temporary").value(false))
                .andRespond(withCreatedEntity(URI.create(USERS_URL + "/" + userId)));

        UUID created = client.createUser(
                new KeycloakUser("ada@example.com", "ada@example.com", "Ada", "Lovelace King", "Secret1234"));

        assertThat(created).isEqualTo(userId);
        server.verify();
    }

    @Test
    void theTokenRequestUsesTheClientCredentialsGrant() {
        expectToken();
        server.expect(requestTo(USERS_URL))
                .andRespond(withCreatedEntity(URI.create(USERS_URL + "/" + UUID.randomUUID())));

        client.createUser(new KeycloakUser("ada@example.com", "ada@example.com", "Ada", "User", "Secret1234"));

        server.verify();
    }

    @Test
    void theServiceAccountTokenIsFetchedOnceAndReused() {
        expectToken();
        server.expect(requestTo(USERS_URL))
                .andRespond(withCreatedEntity(URI.create(USERS_URL + "/" + UUID.randomUUID())));
        server.expect(requestTo(USERS_URL))
                .andRespond(withCreatedEntity(URI.create(USERS_URL + "/" + UUID.randomUUID())));

        client.createUser(new KeycloakUser("a@example.com", "a@example.com", "A", "User", "Secret1234"));
        client.createUser(new KeycloakUser("b@example.com", "b@example.com", "B", "User", "Secret1234"));

        server.verify();
    }

    @Test
    void aConflictOfKeycloakMeansTheEmailIsTaken() {
        expectToken();
        server.expect(requestTo(USERS_URL)).andRespond(withRequestConflict());

        assertThatThrownBy(() -> client.createUser(
                new KeycloakUser("ada@example.com", "ada@example.com", "Ada", "User", "Secret1234")))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code()).isEqualTo("EMAIL_ALREADY_REGISTERED"))
                .satisfies(thrown -> assertThat(((ApiException) thrown).status().value()).isEqualTo(409));
        server.verify();
    }

    @Test
    void aServerErrorOfKeycloakIsServiceUnavailable() {
        expectToken();
        server.expect(requestTo(USERS_URL)).andRespond(withServerError());

        assertThatThrownBy(() -> client.createUser(
                new KeycloakUser("ada@example.com", "ada@example.com", "Ada", "User", "Secret1234")))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code()).isEqualTo("KEYCLOAK_UNAVAILABLE"))
                .satisfies(thrown -> assertThat(((ApiException) thrown).status().value()).isEqualTo(503));
        server.verify();
    }

    @Test
    void anUnreachableKeycloakIsServiceUnavailable() {
        server.expect(requestTo(TOKEN_URL))
                .andRespond(MockRestResponseCreators.withException(new IOException("connection refused")));

        assertThatThrownBy(() -> client.createUser(
                new KeycloakUser("ada@example.com", "ada@example.com", "Ada", "User", "Secret1234")))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code()).isEqualTo("KEYCLOAK_UNAVAILABLE"));
        server.verify();
    }

    @Test
    void assignCustomerRoleDoesNothingWhenTheUserAlreadyHasTheRole() {
        UUID userId = UUID.randomUUID();
        expectToken();
        server.expect(requestTo(mappingsUrl(userId)))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer token-1"))
                .andRespond(withSuccess("[" + DEFAULT_ROLES + "," + CUSTOMER_ROLE + "]", MediaType.APPLICATION_JSON));

        client.assignCustomerRole(userId);

        server.verify();
    }

    @Test
    void assignCustomerRolePostsTheRoleFromTheAvailableMappings() {
        UUID userId = UUID.randomUUID();
        expectToken();
        server.expect(requestTo(mappingsUrl(userId)))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("[" + DEFAULT_ROLES + "]", MediaType.APPLICATION_JSON));
        server.expect(requestTo(mappingsUrl(userId) + "/available"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("[" + CUSTOMER_ROLE + "]", MediaType.APPLICATION_JSON));
        server.expect(requestTo(mappingsUrl(userId)))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$[0].name").value("customer"))
                .andExpect(jsonPath("$[0].id").value("customer-role-id"))
                .andRespond(withNoContent());

        client.assignCustomerRole(userId);

        server.verify();
    }

    @Test
    void assignCustomerRoleFailsWhenTheRoleIsNeitherAssignedNorAvailable() {
        UUID userId = UUID.randomUUID();
        expectToken();
        server.expect(requestTo(mappingsUrl(userId)))
                .andRespond(withSuccess("[" + DEFAULT_ROLES + "]", MediaType.APPLICATION_JSON));
        server.expect(requestTo(mappingsUrl(userId) + "/available"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.assignCustomerRole(userId))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code()).isEqualTo("KEYCLOAK_UNAVAILABLE"))
                .satisfies(thrown -> assertThat(((ApiException) thrown).getMessage()).contains("customer"));
        server.verify();
    }

    @Test
    void deleteUserCallsTheAdminApi() {
        UUID userId = UUID.randomUUID();
        expectToken();
        server.expect(requestTo(USERS_URL + "/" + userId))
                .andExpect(method(HttpMethod.DELETE))
                .andRespond(withNoContent());

        client.deleteUser(userId);

        server.verify();
    }

    private static String mappingsUrl(UUID userId) {
        return USERS_URL + "/" + userId + "/role-mappings/realm";
    }

    private void expectToken() {
        server.expect(requestTo(TOKEN_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().formDataContains(Map.of(
                        "grant_type", "client_credentials",
                        "client_id", "ecom-backend",
                        "client_secret", "s3cret")))
                .andRespond(withSuccess(TOKEN_JSON, MediaType.APPLICATION_JSON));
    }
}
