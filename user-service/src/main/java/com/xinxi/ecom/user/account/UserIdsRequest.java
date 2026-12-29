package com.xinxi.ecom.user.account;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/**
 * Body of {@code POST /internal/v1/users:batch}.
 */
public record UserIdsRequest(@NotNull @Size(max = 100) List<UUID> userIds) {
}
