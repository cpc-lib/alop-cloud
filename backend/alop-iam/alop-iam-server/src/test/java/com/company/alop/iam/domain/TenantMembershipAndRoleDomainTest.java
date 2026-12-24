package com.company.alop.iam.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.iam.api.enums.DataScopeType;
import com.company.alop.iam.api.enums.MembershipStatus;
import com.company.alop.iam.api.enums.RoleStatus;
import com.company.alop.iam.domain.event.MembershipDisabledEvent;
import com.company.alop.iam.domain.event.PermissionChangedEvent;
import com.company.alop.iam.domain.membership.TenantMembership;
import com.company.alop.iam.domain.model.IamDomainException;
import com.company.alop.iam.domain.model.IamErrorCodes;
import com.company.alop.iam.domain.model.MembershipId;
import com.company.alop.iam.domain.model.RoleId;
import com.company.alop.iam.domain.model.TenantId;
import com.company.alop.iam.domain.model.UserId;
import com.company.alop.iam.domain.permission.DataScopeGrant;
import com.company.alop.iam.domain.permission.Permission;
import com.company.alop.iam.domain.policy.TenantIsolationPolicy;
import com.company.alop.iam.domain.role.Role;
import com.company.alop.iam.domain.service.MembershipDomainService;
import com.company.alop.iam.domain.service.PermissionResolutionDomainService;
import com.company.alop.iam.domain.specification.ActiveMembershipSpecification;
import com.company.alop.iam.domain.specification.SameTenantRoleSpecification;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TenantMembershipAndRoleDomainTest {

  private static final TenantId TENANT_A = TenantId.of(1001L);
  private static final TenantId TENANT_B = TenantId.of(2002L);
  private static final Instant NOW = Instant.parse("2026-12-23T05:00:00Z");

  @Test
  void membershipStateMachineFollowsSpecTransitions() {
    TenantMembership membership = TenantMembership.createActive(
        MembershipId.of(1L), TENANT_A, UserId.of(10L), 50L);
    assertEquals(MembershipStatus.ACTIVE, membership.status());

    membership.suspend();
    assertEquals(MembershipStatus.SUSPENDED, membership.status());
    assertEquals(1, membership.version());

    membership.resume();
    assertEquals(MembershipStatus.ACTIVE, membership.status());
    assertEquals(2, membership.version());

    membership.leave();
    assertEquals(MembershipStatus.LEFT, membership.status());
    assertEquals(3, membership.version());

    IamDomainException ex = assertThrows(IamDomainException.class, membership::resume);
    assertEquals(IamErrorCodes.MEMBERSHIP_INVALID_TRANSITION, ex.errorCode());
    assertEquals(3, membership.version());
  }

  @Test
  void roleAssignmentEnforcesActiveMembershipSameTenantAndActiveRole() {
    MembershipDomainService service = new MembershipDomainService();
    TenantMembership membership = TenantMembership.createActive(
        MembershipId.of(1L), TENANT_A, UserId.of(10L), 50L);
    Role roleTenantA = new Role(
        RoleId.of(100L), TENANT_A, "ADMIN", "Admin", RoleStatus.ACTIVE, 2,
        DataScopeType.ORG_AND_CHILD, Set.of(1L, 2L), 0);
    Role roleTenantB = new Role(
        RoleId.of(200L), TENANT_B, "ADMIN", "Admin", RoleStatus.ACTIVE, 2,
        DataScopeType.ALL, Set.of(1L), 0);

    PermissionChangedEvent event = service.assignRole(membership, roleTenantA, NOW);
    assertEquals("ROLE_ASSIGNED", event.changeType());
    assertTrue(membership.roleIds().contains(RoleId.of(100L)));

    IamDomainException mismatch = assertThrows(
        IamDomainException.class, () -> service.assignRole(membership, roleTenantB, NOW));
    assertEquals(IamErrorCodes.ROLE_TENANT_MISMATCH, mismatch.errorCode());

    roleTenantA.disable();
    IamDomainException disabledRole = assertThrows(
        IamDomainException.class, () -> service.assignRole(membership, roleTenantA, NOW));
    assertEquals(IamErrorCodes.ROLE_NOT_ACTIVE, disabledRole.errorCode());

    roleTenantA.activate();
    MembershipDisabledEvent suspended = service.suspend(membership, "Leave of absence", NOW);
    assertEquals("SUSPENDED", suspended.targetStatus());
    IamDomainException inactiveMembership = assertThrows(
        IamDomainException.class, () -> service.assignRole(membership, roleTenantA, NOW));
    assertEquals(IamErrorCodes.MEMBERSHIP_NOT_ACTIVE, inactiveMembership.errorCode());
  }

  @Test
  void permissionResolutionAndDataScopeIsolateTenants() {
    PermissionResolutionDomainService resolver = new PermissionResolutionDomainService();
    Role orgRole = new Role(
        RoleId.of(101L), TENANT_A, "MGR", "Manager", RoleStatus.ACTIVE, 1,
        DataScopeType.ORG_ONLY, Set.of(1L, 2L), 0);
    Role otherTenantRole = new Role(
        RoleId.of(102L), TENANT_B, "SUPER", "Super", RoleStatus.ACTIVE, 3,
        DataScopeType.ALL, Set.of(3L), 0);
    Map<Long, Permission> catalog = Map.of(
        1L, new Permission(1L, "iam:user:read", "Read User", "iam", true),
        2L, new Permission(2L, "iam:user:delete", "Delete User", "iam", false),
        3L, new Permission(3L, "iam:secret:read", "Secret", "iam", true));

    Set<String> perms = resolver.resolveEffectivePermissions(
        TENANT_A, List.of(orgRole, otherTenantRole), catalog);
    assertEquals(Set.of("iam:user:read"), perms);

    DataScopeGrant grant = resolver.resolveDataScope(
        TENANT_A, UserId.of(10L), List.of(orgRole, otherTenantRole), Set.of(50L), Set.of());
    assertEquals(DataScopeType.ORG_ONLY, grant.scopeType());
    assertTrue(grant.canAccessRecord(TENANT_A, 99L, 50L, null));
    assertFalse(grant.canAccessRecord(TENANT_A, 99L, 60L, null));
    assertFalse(grant.canAccessRecord(TENANT_B, 10L, 50L, null));
  }

  @Test
  void tenantIsolationPolicyRejectsZeroAndCrossTenant() {
    IamDomainException zeroEx = assertThrows(
        IamDomainException.class, () -> TenantIsolationPolicy.requirePositiveTenantId(0L));
    assertEquals(IamErrorCodes.PLATFORM_TENANT_ZERO_FORBIDDEN, zeroEx.errorCode());

    IamDomainException crossEx = assertThrows(
        IamDomainException.class, () -> TenantIsolationPolicy.requireSameTenant(TENANT_A, TENANT_B));
    assertEquals(IamErrorCodes.CROSS_TENANT_ACCESS_DENIED, crossEx.errorCode());
  }

  @Test
  void specificationsMatchActiveMembershipAndSameTenantRole() {
    TenantMembership membership = TenantMembership.createActive(
        MembershipId.of(1L), TENANT_A, UserId.of(10L), 50L);
    Role roleA = new Role(
        RoleId.of(100L), TENANT_A, "R1", "R1", RoleStatus.ACTIVE, 1, DataScopeType.SELF_ONLY, Set.of(), 0);
    Role roleB = new Role(
        RoleId.of(200L), TENANT_B, "R2", "R2", RoleStatus.ACTIVE, 1, DataScopeType.SELF_ONLY, Set.of(), 0);

    ActiveMembershipSpecification activeSpec = new ActiveMembershipSpecification();
    SameTenantRoleSpecification sameTenantSpec = new SameTenantRoleSpecification(TENANT_A);

    assertTrue(activeSpec.isSatisfiedBy(membership));
    membership.suspend();
    assertFalse(activeSpec.isSatisfiedBy(membership));
    assertTrue(sameTenantSpec.isSatisfiedBy(roleA));
    assertFalse(sameTenantSpec.isSatisfiedBy(roleB));
  }
}
