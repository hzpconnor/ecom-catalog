package com.xinxi.ecom.user.keycloak;

/**
 * New Keycloak user. The display name is split into first and last name by the caller, because
 * Keycloak requires both to be present.
 */
public record KeycloakUser(String username, String email, String firstName, String lastName, String password) {
}
