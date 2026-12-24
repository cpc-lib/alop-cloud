package com.company.alop.iam.domain.membership;

import com.company.alop.iam.api.enums.MembershipStatus;
import com.company.alop.iam.domain.model.IamDomainException;
import com.company.alop.iam.domain.model.IamErrorCodes;
import com.company.alop.iam.domain.model.MembershipId;
import com.company.alop.iam.domain.model.RoleId;
import com.company.alop.iam.domain.model.TenantId;
import com.company.alop.iam.domain.model.UserId;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Aggregate root representing a user's membership in a single tenant.
 *
 * <p>Implements the exact state machine in {@code spec/alop-v7.0/02-domain/iam-organization/STATE-MACHINE.md}.
 */
public final class TenantMembership {
  private final MembershipId membershipId;
  private final TenantId tenantId;
  private final UserId userId;
  private Long primaryOrgId;
  private MembershipStatus status;
  private final Set<RoleId> roleIds;
  private int version;

  public TenantMembership(
      MembershipId membershipId,
      TenantId tenantId,
      UserId userId,
      Long primaryOrgId,
      MembershipStatus status,
      Set<RoleId> roleIds,
      int version) {
    this.membershipId = Objects.requireNonNull(membershipId, "membershipId must not be null");
    this.tenantId = Objects.requireNonNull(tenantId, "tenantId must not be null");
    this.userId = Objects.requireNonNull(userId, "userId must not be null");
    this.primaryOrgId = primaryOrgId;
    this.status = Objects.requireNonNull(status, "status must not be null");
    this.roleIds = new LinkedHashSet<>(roleIds == null ? Set.of() : roleIds);
    this.version = Math.max(0, version);
  }

  public static TenantMembership createActive(
      MembershipId membershipId, TenantId tenantId, UserId userId, Long primaryOrgId) {
    return new TenantMembership(
        membershipId, tenantId, userId, primaryOrgId, MembershipStatus.ACTIVE, Set.of(), 0);
  }

  public void suspend() {
    transitionTo(MembershipStatus.SUSPENDED);
  }

  public void resume() {
    transitionTo(MembershipStatus.ACTIVE);
  }

  public void leave() {
    transitionTo(MembershipStatus.LEFT);
  }

  public void assignRole(RoleId roleId) {
    Objects.requireNonNull(roleId, "roleId must not be null");
    if (!status.isActive()) {
      throw new IamDomainException(
          IamErrorCodes.MEMBERSHIP_NOT_ACTIVE,
          409,
          "Active tenant membership is required before role assignment");
    }
    if (roleIds.add(roleId)) {
      version++;
    }
  }

  public void revokeRole(RoleId roleId) {
    Objects.requireNonNull(roleId, "roleId must not be null");
    if (roleIds.remove(roleId)) {
      version++;
    }
  }

  public void changePrimaryOrg(Long orgId) {
    if (!Objects.equals(this.primaryOrgId, orgId)) {
      this.primaryOrgId = orgId;
      this.version++;
    }
  }

  private void transitionTo(MembershipStatus target) {
    if (!status.canTransitionTo(target)) {
      throw new IamDomainException(
          IamErrorCodes.MEMBERSHIP_INVALID_TRANSITION,
          409,
          "Invalid TenantMembership transition: " + status + " -> " + target);
    }
    this.status = target;
    this.version++;
  }

  public MembershipId membershipId() {
    return membershipId;
  }

  public TenantId tenantId() {
    return tenantId;
  }

  public UserId userId() {
    return userId;
  }

  public Long primaryOrgId() {
    return primaryOrgId;
  }

  public MembershipStatus status() {
    return status;
  }

  public Set<RoleId> roleIds() {
    return Collections.unmodifiableSet(roleIds);
  }

  public int version() {
    return version;
  }
}
