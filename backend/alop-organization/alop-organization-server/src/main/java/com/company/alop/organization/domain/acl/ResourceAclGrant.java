package com.company.alop.organization.domain.acl;

import com.company.alop.organization.api.enums.PrincipalType;
import com.company.alop.organization.domain.model.EffectiveWindow;
import com.company.alop.organization.domain.model.OrganizationDomainException;
import com.company.alop.organization.domain.model.OrganizationErrorCode;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;

/**
 * Domain model for an explicit {@code resource_acl} grant.
 * Enforces the V7.0 SPEC invariant: resource ACL never grants cross-tenant access.
 */
public record ResourceAclGrant(
    long id,
    long tenantId,
    PrincipalType principalType,
    long principalId,
    String resourceType,
    long resourceId,
    String permissionCode,
    EffectiveWindow effectiveWindow) {

  public ResourceAclGrant {
    if (id <= 0 || principalId <= 0 || resourceId <= 0) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_INVALID_INPUT,
          "id, principalId, and resourceId must be positive");
    }
    if (tenantId <= 0) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ACL_CROSS_TENANT_FORBIDDEN,
          "tenantId must be positive");
    }
    Objects.requireNonNull(principalType, "principalType must not be null");
    if (resourceType == null || resourceType.isBlank()) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_INVALID_INPUT, "resourceType must not be blank");
    }
    if (permissionCode == null || permissionCode.isBlank()) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_INVALID_INPUT, "permissionCode must not be blank");
    }
    resourceType = resourceType.trim().toUpperCase();
    permissionCode = permissionCode.trim();
    Objects.requireNonNull(effectiveWindow, "effectiveWindow must not be null");
  }

  public boolean grants(
      long requestTenantId,
      long membershipId,
      Set<Long> activeTeamIds,
      String requestResourceType,
      long requestResourceId,
      String requestPermissionCode,
      Instant now) {
    if (requestTenantId <= 0 || this.tenantId != requestTenantId) {
      return false;
    }
    if (!this.effectiveWindow.isEffectiveAt(now)) {
      return false;
    }
    if (this.resourceId != requestResourceId
        || !this.resourceType.equalsIgnoreCase(requestResourceType)
        || !this.permissionCode.equals(requestPermissionCode)) {
      return false;
    }
    return switch (this.principalType) {
      case MEMBERSHIP -> this.principalId == membershipId;
      case TEAM -> activeTeamIds != null && activeTeamIds.contains(this.principalId);
    };
  }
}
