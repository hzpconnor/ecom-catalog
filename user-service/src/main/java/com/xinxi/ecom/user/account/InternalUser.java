package com.xinxi.ecom.user.account;

import java.util.UUID;

/**
 * Contact details for other services, see api/user-service.yaml InternalUser.
 */
public record InternalUser(UUID userId, String email, String displayName, String phone) {

    public static InternalUser from(User user) {
        return new InternalUser(user.getId(), user.getEmail(), user.getDisplayName(), user.getPhone());
    }
}
