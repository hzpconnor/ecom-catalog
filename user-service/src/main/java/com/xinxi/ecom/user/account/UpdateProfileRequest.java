package com.xinxi.ecom.user.account;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code PUT /api/v1/users/me}, see api/user-service.yaml UpdateProfileRequest.
 */
public record UpdateProfileRequest(
        @NotBlank @Size(max = 64) String displayName,
        @Size(max = 32) String phone) {
}
