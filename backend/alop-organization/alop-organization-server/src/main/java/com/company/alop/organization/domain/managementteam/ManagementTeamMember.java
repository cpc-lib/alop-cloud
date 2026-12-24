package com.company.alop.organization.domain.managementteam;

import com.company.alop.organization.domain.model.EffectiveWindow;
import com.company.alop.organization.domain.model.OrganizationDomainException;
import com.company.alop.organization.domain.model.OrganizationErrorCode;
import java.time.Instant;
import java.util.Objects;

/**
 * Membership assignment of a tenant user within a {@link ManagementTeam},
 * scoped by an {@link EffectiveWindow}.
 */
public final class ManagementTeamMember {

  public static final String STATUS_ACTIVE = "ACTIVE";
  public static final String STATUS_REMOVED = "REMOVED";

  private final long id;
  private final long tenantId;
  private final long teamId;
  private final long membershipId;
  private final String roleCode;
  private EffectiveWindow effectiveWindow;
  private String status;

  public ManagementTeamMember(
      long id,
      long tenantId,
      long teamId,
      long membershipId,
      String roleCode,
      EffectiveWindow effectiveWindow,
      String status) {
    if (id <= 0 || teamId <= 0 || membershipId <= 0) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_INVALID_INPUT,
          "id, teamId, and membershipId must be positive");
    }
    if (tenantId <= 0) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_CROSS_TENANT_FORBIDDEN,
          "tenantId must be positive");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.teamId = teamId;
    this.membershipId = membershipId;
    this.roleCode = roleCode == null || roleCode.isBlank() ? "MEMBER" : roleCode.trim();
    this.effectiveWindow = Objects.requireNonNull(effectiveWindow, "effectiveWindow must not be null");
    this.status = status == null || status.isBlank() ? STATUS_ACTIVE : status.trim().toUpperCase();
  }

  public boolean isActiveAt(Instant now) {
    return STATUS_ACTIVE.equals(this.status) && this.effectiveWindow.isEffectiveAt(now);
  }

  public void remove(Instant effectiveEnd) {
    if (!STATUS_ACTIVE.equals(this.status)) {
      return;
    }
    if (effectiveEnd != null && effectiveEnd.isAfter(this.effectiveWindow.effectiveFrom())) {
      this.effectiveWindow = this.effectiveWindow.closeAt(effectiveEnd);
    }
    this.status = STATUS_REMOVED;
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public long teamId() { return teamId; }
  public long membershipId() { return membershipId; }
  public String roleCode() { return roleCode; }
  public EffectiveWindow effectiveWindow() { return effectiveWindow; }
  public String status() { return status; }
}
