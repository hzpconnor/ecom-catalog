package com.xinxi.ecom.user.keycloak;

import java.util.UUID;

/**
 * The subset of the Keycloak admin REST API that user-service needs, see domain.md section 3.
 *
 * <p>Failures surface as {@link com.xinxi.ecom.commons.web.ApiException}: 409
 * {@code EMAIL_ALREADY_REGISTERED} when Keycloak already knows the email and 503
 * {@code KEYCLOAK_UNAVAILABLE} when Keycloak cannot be reached or answers with a server error.
 */
public interface KeycloakAdminClient {

    /**
     * Creates an enabled, email verified user with a password credential.
     *
     * @return the Keycloak user id, which is the {@code sub} claim of the access token
     */
    UUID createUser(KeycloakUser user);

    /**
     * Assigns the realm role {@code customer} to the user.
     */
    void assignCustomerRole(UUID userId);

    /**
     * Deletes the user again; used as the compensating action of a failed registration.
     */
    void deleteUser(UUID userId);
}
