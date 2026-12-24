package com.company.alop.organization.domain.resourceresponsibility;

import com.company.alop.organization.api.enums.OwnershipBusinessType;
import com.company.alop.organization.domain.model.EffectiveWindow;
import com.company.alop.organization.domain.model.OrganizationDomainException;
import com.company.alop.organization.domain.model.OrganizationErrorCode;
import java.time.Instant;
import java.util.Objects;

/**
 * Immutable effective-dated ownership transfer audit record ({@code ownership_history}).
 */
public record OwnershipHistory(
    long id,
    long tenantId,
    OwnershipBusinessType businessType,
    long businessId,
    Long oldOwnerId,
    Long newOwnerId,
    String reason,
    long changedBy,
    Instant changedAt,
    EffectiveWindow effectiveWindow) {

  public OwnershipHistory {
    if (id <= 0 || businessId <= 0 || changedBy <= 0) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.OWNERSHIP_TRANSFER_INVALID,
          "id, businessId, and changedBy must be positive");
    }
    if (tenantId <= 0) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_CROSS_TENANT_FORBIDDEN,
          "tenantId must be positive");
    }
    Objects.requireNonNull(businessType, "businessType must not be null");
    Objects.requireNonNull(changedAt, "changedAt must not be null");
    Objects.requireNonNull(effectiveWindow, "effectiveWindow must not be null");
  }

  public static OwnershipHistory recordTransfer(
      long id,
      long tenantId,
      OwnershipBusinessType businessType,
      long businessId,
      Long oldOwnerId,
      Long newOwnerId,
      String reason,
      long changedBy,
      Instant changedAt,
      Instant effectiveFrom,
      Instant effectiveTo) {
    if (newOwnerId == null || newOwnerId <= 0) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.OWNERSHIP_TRANSFER_INVALID,
          "newOwnerId must be positive");
    }
    if (oldOwnerId != null && oldOwnerId.equals(newOwnerId)) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.OWNERSHIP_TRANSFER_INVALID,
          "newOwnerId must differ from oldOwnerId");
    }
    Instant start = effectiveFrom != null ? effectiveFrom : changedAt;
    return new OwnershipHistory(
        id,
        tenantId,
        businessType,
        businessId,
        oldOwnerId,
        newOwnerId,
        reason == null ? "" : reason.trim(),
        changedBy,
        changedAt,
        EffectiveWindow.between(start, effectiveTo));
  }

  public boolean isEffectiveAt(Instant now) {
    return effectiveWindow.isEffectiveAt(now);
  }

  public OwnershipHistory closeAt(Instant end) {
    return new OwnershipHistory(
        id, tenantId, businessType, businessId, oldOwnerId, newOwnerId,
        reason, changedBy, changedAt, effectiveWindow.closeAt(end));
  }
}
