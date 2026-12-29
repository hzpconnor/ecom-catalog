package com.xinxi.ecom.user.account;

import com.xinxi.ecom.commons.web.ApiException;
import com.xinxi.ecom.user.keycloak.KeycloakAdminClient;
import com.xinxi.ecom.user.keycloak.KeycloakUser;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * Registration: the Keycloak user is created first, then the local profile row and the outbox row
 * are written in one transaction. The Keycloak calls deliberately run outside a database
 * transaction, so a local failure can be compensated by deleting the Keycloak user again
 * (domain.md section 4).
 */
@Service
public class RegistrationService {

    private static final Logger log = LoggerFactory.getLogger(RegistrationService.class);

    private final UserRepository userRepository;
    private final UserService userService;
    private final KeycloakAdminClient keycloakAdminClient;

    public RegistrationService(UserRepository userRepository, UserService userService,
            KeycloakAdminClient keycloakAdminClient) {
        this.userRepository = userRepository;
        this.userService = userService;
        this.keycloakAdminClient = keycloakAdminClient;
    }

    public UserProfile register(RegisterRequest request) {
        String email = request.email().trim();
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw alreadyRegistered(email);
        }

        String displayName = request.displayName().trim();
        DisplayName names = DisplayName.split(displayName);
        UUID userId = keycloakAdminClient.createUser(
                new KeycloakUser(email, email, names.firstName(), names.lastName(), request.password()));

        try {
            keycloakAdminClient.assignCustomerRole(userId);
        } catch (RuntimeException e) {
            compensate(userId);
            throw e;
        }

        try {
            return userService.createRegisteredUser(userId, email, displayName, request.phone());
        } catch (DataIntegrityViolationException e) {
            compensate(userId);
            throw alreadyRegistered(email);
        } catch (RuntimeException e) {
            compensate(userId);
            throw e;
        }
    }

    private void compensate(UUID userId) {
        try {
            keycloakAdminClient.deleteUser(userId);
        } catch (RuntimeException e) {
            log.error("Keycloak user {} could not be deleted after a failed registration", userId, e);
        }
    }

    private static ApiException alreadyRegistered(String email) {
        return ApiException.conflict("EMAIL_ALREADY_REGISTERED", "Email " + email + " is already registered");
    }
}
