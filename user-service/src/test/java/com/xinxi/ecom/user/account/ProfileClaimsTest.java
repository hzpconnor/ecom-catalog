package com.xinxi.ecom.user.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.xinxi.ecom.commons.web.ApiException;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;

class ProfileClaimsTest {

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void displayNameComesFromTheNameClaim() {
        ProfileClaims claims = ProfileClaims.of(UUID.randomUUID(), "alice@example.com", "Alice Example", "alice");

        assertThat(claims.email()).isEqualTo("alice@example.com");
        assertThat(claims.displayName()).isEqualTo("Alice Example");
    }

    @Test
    void displayNameFallsBackToThePreferredUsername() {
        ProfileClaims claims = ProfileClaims.of(UUID.randomUUID(), "alice@example.com", "  ", "alice");

        assertThat(claims.displayName()).isEqualTo("alice");
    }

    @Test
    void displayNameFallsBackToTheLocalPartOfTheEmail() {
        ProfileClaims claims = ProfileClaims.of(UUID.randomUUID(), "alice@example.com", null, null);

        assertThat(claims.displayName()).isEqualTo("alice");
    }

    @Test
    void emailFallsBackToThePreferredUsernameWhenTheScopeIsMissing() {
        ProfileClaims claims = ProfileClaims.of(UUID.randomUUID(), null, "Alice Example", "alice@example.com");

        assertThat(claims.email()).isEqualTo("alice@example.com");
    }

    @Test
    void aTokenWithoutEmailAndUsernameIsRejected() {
        UUID userId = UUID.randomUUID();

        assertThatThrownBy(() -> ProfileClaims.of(userId, " ", null, " "))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> {
                    ApiException exception = (ApiException) thrown;
                    assertThat(exception.code()).isEqualTo("UNAUTHORIZED");
                    assertThat(exception.status().value()).isEqualTo(401);
                });
    }

    @Test
    void valuesAreTrimmedAndKeptInsideTheColumnLength() {
        ProfileClaims claims = ProfileClaims.of(UUID.randomUUID(), "  alice@example.com  ", " " + "n".repeat(80) + " ",
                null);

        assertThat(claims.email()).isEqualTo("alice@example.com");
        assertThat(claims.displayName()).hasSize(64);
    }

    @Test
    void currentRequiresAnAuthenticatedToken() {
        SecurityContextHolder.clearContext();

        assertThatThrownBy(ProfileClaims::current)
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code()).isEqualTo("UNAUTHORIZED"));
    }
}
