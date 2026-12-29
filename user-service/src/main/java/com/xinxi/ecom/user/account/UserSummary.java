package com.xinxi.ecom.user.account;

import java.time.Instant;
import java.util.UUID;

/**
 * Row of the admin user list, see api/user-service.yaml UserSummary.
 */
public record UserSummary(
        UUID userId,
        String email,
        String displayName,
        UserStatus status,
        Instant createdAt) {

    public static UserSummary from(User user) {
        return new UserSummary(user.getId(), user.getEmail(), user.getDisplayName(), user.getStatus(),
                user.getCreatedAt());
    }
}
