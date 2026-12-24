package com.company.alop.iam.domain.supportsession;

import com.company.alop.iam.api.enums.SupportSessionStatus;
import com.company.alop.iam.domain.model.IamDomainException;
import com.company.alop.iam.domain.model.IamErrorCodes;
import com.company.alop.iam.domain.model.TenantId;
import com.company.alop.iam.domain.model.UserId;
import java.time.Instant;
import java.util.Objects;

/**
 * Time-boxed, audited platform support session required before a platform administrator
 * can access tenant business data.
 */
public final class SupportSession {
  private final String sessionId;
  private final UserId staffUserId;
  private final TenantId targetTenantId;
  private final String reason;
  private final String scope;
  private SupportSessionStatus status;
  private final Instant createdAt;
  private final Instant expiresAt;
  private Instant revokedAt;

  public SupportSession(
      String sessionId,
      UserId staffUserId,
      TenantId targetTenantId,
      String reason,
      String scope,
      SupportSessionStatus status,
      Instant createdAt,
      Instant expiresAt,
      Instant revokedAt) {
    if (sessionId == null || sessionId.isBlank()) {
      throw new IamDomainException(IamErrorCodes.INVALID_IDENTIFIER, 400, "sessionId is required");
    }
    if (reason == null || reason.isBlank()) {
      throw new IamDomainException(IamErrorCodes.INVALID_IDENTIFIER, 400, "reason is required");
    }
    this.sessionId = sessionId.trim();
    this.staffUserId = Objects.requireNonNull(staffUserId, "staffUserId must not be null");
    this.targetTenantId = Objects.requireNonNull(targetTenantId, "targetTenantId must not be null");
    this.reason = reason.trim();
    this.scope = scope == null || scope.isBlank() ? "READ_ONLY" : scope.trim().toUpperCase();
    this.status = Objects.requireNonNull(status, "status must not be null");
    this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
    this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt must not be null");
    if (!expiresAt.isAfter(createdAt)) {
      throw new IamDomainException(
          IamErrorCodes.SUPPORT_SESSION_EXPIRED, 400, "expiresAt must be after createdAt");
    }
    this.revokedAt = revokedAt;
  }

  public boolean isActiveAt(Instant now) {
    Objects.requireNonNull(now, "now must not be null");
    return status == SupportSessionStatus.ACTIVE && expiresAt.isAfter(now);
  }

  public boolean coversTenant(TenantId tenantId) {
    return targetTenantId.equals(tenantId);
  }

  public boolean coversScope(String requiredScope) {
    if (requiredScope == null || requiredScope.isBlank()) {
      return true;
    }
    String normalized = requiredScope.trim().toUpperCase();
    return "FULL".equals(scope) || scope.equals(normalized);
  }

  public void requireUsableFor(TenantId tenantId, String requiredScope, Instant now) {
    if (status == SupportSessionStatus.REVOKED) {
      throw new IamDomainException(
          IamErrorCodes.SUPPORT_SESSION_REVOKED, 403, "SupportSession has been revoked");
    }
    if (status == SupportSessionStatus.EXPIRED || !expiresAt.isAfter(now)) {
      throw new IamDomainException(
          IamErrorCodes.SUPPORT_SESSION_EXPIRED, 403, "SupportSession has expired");
    }
    if (!coversTenant(tenantId)) {
      throw new IamDomainException(
          IamErrorCodes.CROSS_TENANT_ACCESS_DENIED, 403, "SupportSession does not cover target tenant");
    }
    if (!coversScope(requiredScope)) {
      throw new IamDomainException(
          IamErrorCodes.SUPPORT_SESSION_SCOPE_DENIED, 403, "SupportSession scope does not permit action");
    }
  }

  public void revoke(Instant now) {
    Objects.requireNonNull(now, "now must not be null");
    if (this.status == SupportSessionStatus.ACTIVE) {
      this.status = SupportSessionStatus.REVOKED;
      this.revokedAt = now;
    }
  }

  public String sessionId() {
    return sessionId;
  }

  public UserId staffUserId() {
    return staffUserId;
  }

  public TenantId targetTenantId() {
    return targetTenantId;
  }

  public String reason() {
    return reason;
  }

  public String scope() {
    return scope;
  }

  public SupportSessionStatus status() {
    return status;
  }

  public Instant createdAt() {
    return createdAt;
  }

  public Instant expiresAt() {
    return expiresAt;
  }

  public Instant revokedAt() {
    return revokedAt;
  }
}
