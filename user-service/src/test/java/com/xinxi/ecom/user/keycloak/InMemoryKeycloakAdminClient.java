package com.xinxi.ecom.user.keycloak;

import com.xinxi.ecom.commons.web.ApiException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import org.springframework.http.HttpStatus;

/**
 * Hand written fake of the Keycloak admin API for the integration test: it records every call, so a
 * test can assert the compensating delete, and it can simulate an unreachable Keycloak.
 *
 * <p>{@code customer} is a realm default role, so a created user has it from the start unless a
 * test switches that off; {@link #roleAssignments()} then shows the users that received the role
 * afterwards.
 */
public class InMemoryKeycloakAdminClient implements KeycloakAdminClient {

    private final Map<UUID, KeycloakUser> users = new ConcurrentHashMap<>();
    private final Set<UUID> customerRole = ConcurrentHashMap.newKeySet();
    private final List<UUID> created = new CopyOnWriteArrayList<>();
    private final List<UUID> deleted = new CopyOnWriteArrayList<>();
    private final List<UUID> roleAssignments = new CopyOnWriteArrayList<>();

    private volatile Consumer<KeycloakUser> createHook = user -> { };
    private volatile boolean unavailable;
    private volatile boolean customerRoleIsDefault = true;

    public void setUnavailable(boolean unavailable) {
        this.unavailable = unavailable;
    }

    public void setCustomerRoleIsDefault(boolean customerRoleIsDefault) {
        this.customerRoleIsDefault = customerRoleIsDefault;
    }

    /**
     * Runs while a user is being created, before the local profile row is written. A test uses it
     * to let a concurrent registration win the race for an email address.
     */
    public void setCreateHook(Consumer<KeycloakUser> createHook) {
        this.createHook = createHook == null ? user -> { } : createHook;
    }

    @Override
    public UUID createUser(KeycloakUser user) {
        requireAvailable();
        for (KeycloakUser existing : users.values()) {
            if (existing.email().equalsIgnoreCase(user.email())) {
                throw ApiException.conflict("EMAIL_ALREADY_REGISTERED",
                        "Keycloak already knows " + user.email());
            }
        }
        UUID userId = UUID.randomUUID();
        users.put(userId, user);
        created.add(userId);
        if (customerRoleIsDefault) {
            customerRole.add(userId);
        }
        createHook.accept(user);
        return userId;
    }

    @Override
    public void assignCustomerRole(UUID userId) {
        requireAvailable();
        if (!users.containsKey(userId)) {
            throw ApiException.notFound("USER_NOT_FOUND", "Keycloak user " + userId + " does not exist");
        }
        if (customerRole.add(userId)) {
            roleAssignments.add(userId);
        }
    }

    @Override
    public void deleteUser(UUID userId) {
        requireAvailable();
        users.remove(userId);
        customerRole.remove(userId);
        deleted.add(userId);
    }

    public List<UUID> createdUserIds() {
        return new ArrayList<>(created);
    }

    public List<UUID> deletedUserIds() {
        return new ArrayList<>(deleted);
    }

    /**
     * Users that received the customer role after they had been created.
     */
    public List<UUID> roleAssignments() {
        return new ArrayList<>(roleAssignments);
    }

    public boolean hasCustomerRole(UUID userId) {
        return customerRole.contains(userId);
    }

    public Optional<KeycloakUser> user(UUID userId) {
        return Optional.ofNullable(users.get(userId));
    }

    private void requireAvailable() {
        if (unavailable) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "KEYCLOAK_UNAVAILABLE", "Service unavailable",
                    "Keycloak is not reachable");
        }
    }
}
