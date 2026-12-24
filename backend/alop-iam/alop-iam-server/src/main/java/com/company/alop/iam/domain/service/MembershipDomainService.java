package com.company.alop.iam.domain.service;

import com.company.alop.iam.domain.event.MembershipDisabledEvent;
import com.company.alop.iam.domain.event.PermissionChangedEvent;
import com.company.alop.iam.domain.membership.TenantMembership;
import com.company.alop.iam.domain.policy.RoleAssignmentPolicy;
import com.company.alop.iam.domain.role.Role;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Pure domain service coordinating membership lifecycle transitions and role assignments. */
public final class MembershipDomainService {

  public PermissionChangedEvent assignRole(TenantMembership membership, Role role, Instant now) {
    RoleAssignmentPolicy.validateAssignment(membership, role);
    membership.assignRole(role.roleId());
    return new PermissionChangedEvent(
        UUID.randomUUID().toString(),
        membership.tenantId().value(),
        role.roleId().value(),
        membership.membershipId().value(),
        "ROLE_ASSIGNED",
        Objects.requireNonNull(now, "now must not be null"));
  }

  public MembershipDisabledEvent suspend(TenantMembership membership, String reason, Instant now) {
    Objects.requireNonNull(membership, "membership must not be null");
    membership.suspend();
    return new MembershipDisabledEvent(
        UUID.randomUUID().toString(),
        membership.tenantId().value(),
        membership.membershipId().value(),
        membership.userId().value(),
        membership.status().name(),
        reason == null ? "" : reason.trim(),
        Objects.requireNonNull(now, "now must not be null"));
  }

  public MembershipDisabledEvent leave(TenantMembership membership, String reason, Instant now) {
    Objects.requireNonNull(membership, "membership must not be null");
    membership.leave();
    return new MembershipDisabledEvent(
        UUID.randomUUID().toString(),
        membership.tenantId().value(),
        membership.membershipId().value(),
        membership.userId().value(),
        membership.status().name(),
        reason == null ? "" : reason.trim(),
        Objects.requireNonNull(now, "now must not be null"));
  }
}
