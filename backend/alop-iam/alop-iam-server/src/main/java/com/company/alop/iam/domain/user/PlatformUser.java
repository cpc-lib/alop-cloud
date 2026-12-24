package com.company.alop.iam.domain.user;

import com.company.alop.iam.domain.model.UserId;
import java.util.Objects;

/** Platform operator identity; never requires {@code tenant_user_membership}. */
public record PlatformUser(UserId userId, String username, String status) {
  public static final String STATUS_ACTIVE = "ACTIVE";

  public PlatformUser {
    Objects.requireNonNull(userId, "userId must not be null");
    if (username == null || username.isBlank()) {
      throw new IllegalArgumentException("username is required");
    }
    username = username.trim();
    status = status == null || status.isBlank() ? "DISABLED" : status.trim().toUpperCase();
  }

  public boolean isActive() {
    return STATUS_ACTIVE.equals(status);
  }
}
