package com.company.alop.iam.domain.user;

import com.company.alop.iam.domain.model.UserId;
import java.util.Objects;

/** Lightweight domain identity for a tenant-facing user account. */
public record TenantUserIdentity(UserId userId, String username, String displayName) {
  public TenantUserIdentity {
    Objects.requireNonNull(userId, "userId must not be null");
    if (username == null || username.isBlank()) {
      throw new IllegalArgumentException("username is required");
    }
    username = username.trim();
    displayName = displayName == null || displayName.isBlank() ? username : displayName.trim();
  }
}
