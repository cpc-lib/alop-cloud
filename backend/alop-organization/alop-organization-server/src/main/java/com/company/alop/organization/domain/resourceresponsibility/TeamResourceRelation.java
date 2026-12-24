package com.company.alop.organization.domain.resourceresponsibility;

import com.company.alop.organization.api.enums.ResourceRelationType;
import com.company.alop.organization.domain.model.EffectiveWindow;
import com.company.alop.organization.domain.model.OrganizationDomainException;
import com.company.alop.organization.domain.model.OrganizationErrorCode;
import java.time.Instant;
import java.util.Objects;

/**
 * Effective-dated responsibility binding between a management team and a business resource.
 */
public record TeamResourceRelation(
    long id,
    long tenantId,
    long teamId,
    String resourceType,
    long resourceId,
    ResourceRelationType relationType,
    EffectiveWindow effectiveWindow) {

  public TeamResourceRelation {
    if (id <= 0 || teamId <= 0 || resourceId <= 0) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_INVALID_INPUT,
          "id, teamId, and resourceId must be positive");
    }
    if (tenantId <= 0) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_CROSS_TENANT_FORBIDDEN,
          "tenantId must be positive");
    }
    if (resourceType == null || resourceType.isBlank()) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_INVALID_INPUT,
          "resourceType must not be blank");
    }
    resourceType = resourceType.trim().toUpperCase();
    relationType = relationType == null ? ResourceRelationType.PRIMARY : relationType;
    Objects.requireNonNull(effectiveWindow, "effectiveWindow must not be null");
  }

  public boolean isEffectiveAt(Instant now) {
    return effectiveWindow.isEffectiveAt(now);
  }

  public boolean covers(long requestTenantId, String requestResourceType, long requestResourceId, Instant now) {
    return this.tenantId == requestTenantId
        && this.resourceId == requestResourceId
        && this.resourceType.equalsIgnoreCase(requestResourceType)
        && isEffectiveAt(now);
  }
}
