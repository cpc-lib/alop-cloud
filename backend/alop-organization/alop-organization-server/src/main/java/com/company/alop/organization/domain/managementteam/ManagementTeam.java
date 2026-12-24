package com.company.alop.organization.domain.managementteam;

import com.company.alop.organization.api.enums.OrganizationStatus;
import com.company.alop.organization.domain.model.OrganizationDomainException;
import com.company.alop.organization.domain.model.OrganizationErrorCode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Aggregate root for a tenant's {@code ManagementTeam}, protected by optimistic {@code version}.
 */
public final class ManagementTeam {

  private final long id;
  private final long tenantId;
  private final String teamCode;
  private String teamName;
  private OrganizationStatus status;
  private int version;
  private final List<ManagementTeamMember> members = new ArrayList<>();

  public ManagementTeam(
      long id,
      long tenantId,
      String teamCode,
      String teamName,
      OrganizationStatus status,
      int version) {
    if (id <= 0) {
      throw new OrganizationDomainException(OrganizationErrorCode.ORG_INVALID_INPUT, "id must be positive");
    }
    if (tenantId <= 0) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_CROSS_TENANT_FORBIDDEN, "tenantId must be positive");
    }
    if (teamCode == null || teamCode.isBlank()) {
      throw new OrganizationDomainException(OrganizationErrorCode.ORG_INVALID_INPUT, "teamCode must not be blank");
    }
    if (teamName == null || teamName.isBlank()) {
      throw new OrganizationDomainException(OrganizationErrorCode.ORG_INVALID_INPUT, "teamName must not be blank");
    }
    if (version < 0) {
      throw new OrganizationDomainException(OrganizationErrorCode.ORG_INVALID_INPUT, "version must be >= 0");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.teamCode = teamCode.trim();
    this.teamName = teamName.trim();
    this.status = status == null ? OrganizationStatus.ACTIVE : status;
    this.version = version;
  }

  public static ManagementTeam create(long id, long tenantId, String teamCode, String teamName) {
    return new ManagementTeam(id, tenantId, teamCode, teamName, OrganizationStatus.ACTIVE, 0);
  }

  public void assertExpectedVersion(int expectedVersion) {
    if (this.version != expectedVersion) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.TEAM_VERSION_CONFLICT,
          "Expected team version " + expectedVersion + " but was " + this.version);
    }
  }

  public void rename(String newName, int expectedVersion) {
    assertExpectedVersion(expectedVersion);
    if (newName == null || newName.isBlank()) {
      throw new OrganizationDomainException(OrganizationErrorCode.ORG_INVALID_INPUT, "teamName must not be blank");
    }
    this.teamName = newName.trim();
    this.version++;
  }

  public void addMember(ManagementTeamMember member) {
    Objects.requireNonNull(member, "member must not be null");
    if (member.tenantId() != this.tenantId || member.teamId() != this.id) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_CROSS_TENANT_FORBIDDEN,
          "Team member does not belong to this tenant/team");
    }
    this.members.add(member);
    this.version++;
  }

  public void removeMember(long membershipId, Instant effectiveEnd) {
    for (ManagementTeamMember member : members) {
      if (member.membershipId() == membershipId && ManagementTeamMember.STATUS_ACTIVE.equals(member.status())) {
        member.remove(effectiveEnd);
        this.version++;
      }
    }
  }

  public List<ManagementTeamMember> activeMembersAt(Instant now) {
    if (this.status != OrganizationStatus.ACTIVE) {
      return List.of();
    }
    return members.stream().filter(m -> m.isActiveAt(now)).toList();
  }

  public void deactivate() {
    if (this.status != OrganizationStatus.ACTIVE) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.TEAM_STATUS_INVALID_TRANSITION,
          "Only ACTIVE team can be deactivated");
    }
    this.status = OrganizationStatus.INACTIVE;
    this.version++;
  }

  public void activate() {
    if (this.status != OrganizationStatus.INACTIVE) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.TEAM_STATUS_INVALID_TRANSITION,
          "Only INACTIVE team can be activated");
    }
    this.status = OrganizationStatus.ACTIVE;
    this.version++;
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public String teamCode() { return teamCode; }
  public String teamName() { return teamName; }
  public OrganizationStatus status() { return status; }
  public int version() { return version; }
  public List<ManagementTeamMember> members() { return Collections.unmodifiableList(members); }
}
