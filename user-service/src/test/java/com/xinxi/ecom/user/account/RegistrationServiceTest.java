package com.xinxi.ecom.user.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;

import com.xinxi.ecom.commons.web.ApiException;
import com.xinxi.ecom.user.keycloak.KeycloakAdminClient;
import com.xinxi.ecom.user.keycloak.KeycloakUser;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

@ExtendWith(MockitoExtension.class)
class RegistrationServiceTest {

    private static final UUID USER_ID = UUID.fromString("22222222-2222-4222-8222-222222222201");

    @Mock
    private UserRepository userRepository;

    @Mock
    private UserService userService;

    @Mock
    private KeycloakAdminClient keycloakAdminClient;

    @InjectMocks
    private RegistrationService registrationService;

    @Test
    void registerCreatesTheKeycloakUserTheRoleAndTheLocalProfile() {
        given(userRepository.existsByEmailIgnoreCase("ada@example.com")).willReturn(false);
        given(keycloakAdminClient.createUser(any(KeycloakUser.class))).willReturn(USER_ID);
        given(userService.createRegisteredUser(eq(USER_ID), eq("ada@example.com"), eq("Ada Lovelace King"), eq("13800000000")))
                .willReturn(profile());

        UserProfile result = registrationService.register(
                new RegisterRequest(" ada@example.com ", "Secret1234", " Ada Lovelace King ", "13800000000"));

        assertThat(result).isEqualTo(profile());
        ArgumentCaptor<KeycloakUser> created = ArgumentCaptor.forClass(KeycloakUser.class);
        then(keycloakAdminClient).should().createUser(created.capture());
        assertThat(created.getValue().username()).isEqualTo("ada@example.com");
        assertThat(created.getValue().email()).isEqualTo("ada@example.com");
        assertThat(created.getValue().firstName()).isEqualTo("Ada");
        assertThat(created.getValue().lastName()).isEqualTo("Lovelace King");
        assertThat(created.getValue().password()).isEqualTo("Secret1234");
        then(keycloakAdminClient).should().assignCustomerRole(USER_ID);
        then(keycloakAdminClient).shouldHaveNoMoreInteractions();
    }

    @Test
    void registerRejectsAnEmailThatIsAlreadyKnownBeforeCallingKeycloak() {
        given(userRepository.existsByEmailIgnoreCase("ada@example.com")).willReturn(true);

        assertThatThrownBy(() -> registrationService.register(
                new RegisterRequest("ada@example.com", "Secret1234", "Ada", null)))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code()).isEqualTo("EMAIL_ALREADY_REGISTERED"));
        then(keycloakAdminClient).shouldHaveNoInteractions();
        then(userService).shouldHaveNoInteractions();
    }

    @Test
    void registerDeletesTheKeycloakUserWhenTheLocalInsertViolatesAConstraint() {
        given(userRepository.existsByEmailIgnoreCase(anyString())).willReturn(false);
        given(keycloakAdminClient.createUser(any(KeycloakUser.class))).willReturn(USER_ID);
        willThrow(new DataIntegrityViolationException("duplicate key"))
                .given(userService).createRegisteredUser(any(), anyString(), anyString(), any());

        assertThatThrownBy(() -> registrationService.register(
                new RegisterRequest("ada@example.com", "Secret1234", "Ada", null)))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code()).isEqualTo("EMAIL_ALREADY_REGISTERED"));
        then(keycloakAdminClient).should().deleteUser(USER_ID);
    }

    @Test
    void registerDeletesTheKeycloakUserWhenTheLocalProfileFailsForAnotherReason() {
        given(userRepository.existsByEmailIgnoreCase(anyString())).willReturn(false);
        given(keycloakAdminClient.createUser(any(KeycloakUser.class))).willReturn(USER_ID);
        IllegalStateException failure = new IllegalStateException("outbox down");
        willThrow(failure).given(userService).createRegisteredUser(any(), anyString(), anyString(), any());

        assertThatThrownBy(() -> registrationService.register(
                new RegisterRequest("ada@example.com", "Secret1234", "Ada", null)))
                .isSameAs(failure);
        then(keycloakAdminClient).should().deleteUser(USER_ID);
    }

    @Test
    void registerDeletesTheKeycloakUserWhenTheRoleCannotBeAssigned() {
        given(userRepository.existsByEmailIgnoreCase(anyString())).willReturn(false);
        given(keycloakAdminClient.createUser(any(KeycloakUser.class))).willReturn(USER_ID);
        ApiException failure = new ApiException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                "KEYCLOAK_UNAVAILABLE", "Service unavailable", "Keycloak is down");
        willThrow(failure).given(keycloakAdminClient).assignCustomerRole(USER_ID);

        assertThatThrownBy(() -> registrationService.register(
                new RegisterRequest("ada@example.com", "Secret1234", "Ada", null)))
                .isSameAs(failure);
        then(keycloakAdminClient).should().deleteUser(USER_ID);
        then(userService).shouldHaveNoInteractions();
    }

    private static UserProfile profile() {
        return new UserProfile(USER_ID, "ada@example.com", "Ada Lovelace King", "13800000000", UserStatus.ACTIVE,
                Instant.parse("2026-12-29T12:00:00Z"));
    }
}
