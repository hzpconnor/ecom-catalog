package com.xinxi.ecom.user.account;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * Body of {@code PATCH /api/v1/admin/users/{userId}/status}. An unknown value is a validation
 * error, so the enum of the contract is enforced without leaking a Jackson error.
 */
public record UpdateStatusRequest(@NotBlank @Pattern(regexp = "ACTIVE|DISABLED") String status) {
}
