package com.xinxi.ecom.user.account;

import java.time.Instant;
import java.util.UUID;

/**
 * Profile of a customer, see api/user-service.yaml UserProfile.
 */
public record UserProfile(
        UUID userId,
        String email,
        String displayName,
        String phone,
        UserStatus status,
        Instant createdAt) {

    public static UserProfile from(User user) {
        return new UserProfile(user.getId(), user.getEmail(), user.getDisplayName(), user.getPhone(),
                user.getStatus(), user.getCreatedAt());
    }
}
