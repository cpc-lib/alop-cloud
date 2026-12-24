package com.company.alop.iam.domain.session;

import com.company.alop.iam.domain.model.MembershipId;
import com.company.alop.iam.domain.model.TenantId;
import com.company.alop.iam.domain.model.UserId;
import java.time.Instant;
import java.util.Objects;

/** Domain representation of an authenticated user session. */
public final class UserSession {
  private final String sessionId;
  private final UserId userId;
  private final TenantId tenantId;
  private final MembershipId membershipId;
  private final Instant issuedAt;
  private final Instant expiresAt;
  private Instant revokedAt;

  public UserSession(
      String sessionId,
      UserId userId,
      TenantId tenantId,
      MembershipId membershipId,
      Instant issuedAt,
      Instant expiresAt,
      Instant revokedAt) {
    if (sessionId == null || sessionId.isBlank()) {
      throw new IllegalArgumentException("sessionId is required");
    }
    this.sessionId = sessionId.trim();
    this.userId = Objects.requireNonNull(userId, "userId must not be null");
    this.tenantId = Objects.requireNonNull(tenantId, "tenantId must not be null");
    this.membershipId = Objects.requireNonNull(membershipId, "membershipId must not be null");
    this.issuedAt = Objects.requireNonNull(issuedAt, "issuedAt must not be null");
    this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt must not be null");
    if (!expiresAt.isAfter(issuedAt)) {
      throw new IllegalArgumentException("expiresAt must be after issuedAt");
    }
    this.revokedAt = revokedAt;
  }

  public boolean isExpired(Instant now) {
    return !expiresAt.isAfter(Objects.requireNonNull(now, "now must not be null"));
  }

  public boolean isRevoked() {
    return revokedAt != null;
  }

  public boolean isActiveAt(Instant now) {
    return !isRevoked() && !isExpired(now);
  }

  public void revoke(Instant now) {
    if (this.revokedAt == null) {
      this.revokedAt = Objects.requireNonNull(now, "now must not be null");
    }
  }

  public String sessionId() {
    return sessionId;
  }

  public UserId userId() {
    return userId;
  }

  public TenantId tenantId() {
    return tenantId;
  }

  public MembershipId membershipId() {
    return membershipId;
  }

  public Instant issuedAt() {
    return issuedAt;
  }

  public Instant expiresAt() {
    return expiresAt;
  }

  public Instant revokedAt() {
    return revokedAt;
  }
}
