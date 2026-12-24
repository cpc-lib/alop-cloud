package com.company.alop.organization.domain.resourceresponsibility;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.organization.api.enums.OwnershipBusinessType;
import com.company.alop.organization.api.enums.PrincipalType;
import com.company.alop.organization.api.enums.ResourceRelationType;
import com.company.alop.organization.domain.acl.ResourceAclEvaluator;
import com.company.alop.organization.domain.acl.ResourceAclGrant;
import com.company.alop.organization.domain.managementteam.ManagementTeam;
import com.company.alop.organization.domain.managementteam.ManagementTeamMember;
import com.company.alop.organization.domain.model.EffectiveWindow;
import com.company.alop.organization.domain.model.OrganizationDomainException;
import com.company.alop.organization.domain.model.OrganizationErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ManagementTeamAndResponsibilityDomainTest {

  private static final Instant T0 = Instant.parse("2026-12-01T00:00:00Z");
  private static final Instant T1 = Instant.parse("2026-12-10T00:00:00Z");
  private static final Instant T2 = Instant.parse("2026-12-20T00:00:00Z");

  @Test
  void enforcesOptimisticVersionAndEffectiveWindowOnManagementTeam() {
    ManagementTeam team = ManagementTeam.create(100L, 10L, "OPS", "Operations");
    team.rename("Operations East", 0);
    assertEquals(1, team.version());

    OrganizationDomainException conflict = assertThrows(
        OrganizationDomainException.class, () -> team.rename("Stale", 0));
    assertEquals(OrganizationErrorCode.TEAM_VERSION_CONFLICT, conflict.errorCode());

    ManagementTeamMember active = new ManagementTeamMember(
        1L, 10L, team.id(), 50L, "LEAD", EffectiveWindow.between(T0, T2), "ACTIVE");
    ManagementTeamMember expired = new ManagementTeamMember(
        2L, 10L, team.id(), 51L, "MEMBER", EffectiveWindow.between(T0, T1), "ACTIVE");
    team.addMember(active);
    team.addMember(expired);

    assertEquals(1, team.activeMembersAt(T1).size());
    assertEquals(50L, team.activeMembersAt(T1).get(0).membershipId());
    assertTrue(team.activeMembersAt(T2).isEmpty());

    // Cross-tenant member is rejected
    ManagementTeamMember foreign = new ManagementTeamMember(
        3L, 20L, team.id(), 99L, "MEMBER", EffectiveWindow.startingAt(T0), "ACTIVE");
    assertThrows(OrganizationDomainException.class, () -> team.addMember(foreign));
  }

  @Test
  void validatesEffectiveDatedOwnershipHistory() {
    OwnershipHistory history = OwnershipHistory.recordTransfer(
        1L, 10L, OwnershipBusinessType.CUSTOMER, 500L, 11L, 22L,
        "reassignment", 1L, T1, T1, T2);
    assertFalse(history.isEffectiveAt(T0));
    assertTrue(history.isEffectiveAt(T1));
    assertFalse(history.isEffectiveAt(T2));

    OwnershipHistory closed = history.closeAt(T1.plusSeconds(3600));
    assertFalse(closed.isEffectiveAt(T1.plusSeconds(3600)));

    // Same old/new owner rejected
    OrganizationDomainException sameOwner = assertThrows(
        OrganizationDomainException.class,
        () -> OwnershipHistory.recordTransfer(
            2L, 10L, OwnershipBusinessType.ASSET, 600L, 11L, 11L, "noop", 1L, T1, T1, null));
    assertEquals(OrganizationErrorCode.OWNERSHIP_TRANSFER_INVALID, sameOwner.errorCode());
  }

  @Test
  void enforcesTenantIsolationAndEffectiveWindowOnResourceResponsibilityAndAcl() {
    TeamResourceRelation relation = new TeamResourceRelation(
        1L, 10L, 100L, "ASSET", 900L, ResourceRelationType.PRIMARY, EffectiveWindow.between(T0, T2));
    assertTrue(relation.covers(10L, "asset", 900L, T1));
    assertFalse(relation.covers(20L, "ASSET", 900L, T1));
    assertFalse(relation.covers(10L, "ASSET", 900L, T2));

    ResourceAclGrant membershipGrant = new ResourceAclGrant(
        10L, 10L, PrincipalType.MEMBERSHIP, 50L, "ASSET", 901L, "asset:read", EffectiveWindow.between(T0, T2));
    ResourceAclGrant teamGrant = new ResourceAclGrant(
        11L, 10L, PrincipalType.TEAM, 100L, "ASSET", 902L, "asset:write", EffectiveWindow.startingAt(T0));
    List<ResourceAclGrant> grants = List.of(membershipGrant, teamGrant);

    assertTrue(ResourceAclEvaluator.isGranted(grants, 10L, 50L, Set.of(), "ASSET", 901L, "asset:read", T1));
    assertFalse(ResourceAclEvaluator.isGranted(grants, 20L, 50L, Set.of(), "ASSET", 901L, "asset:read", T1));
    assertFalse(ResourceAclEvaluator.isGranted(grants, 10L, 50L, Set.of(), "ASSET", 901L, "asset:read", T2));
    assertTrue(ResourceAclEvaluator.isGranted(grants, 10L, 60L, Set.of(100L), "ASSET", 902L, "asset:write", T2));
    assertFalse(ResourceAclEvaluator.isGranted(grants, 10L, 60L, Set.of(999L), "ASSET", 902L, "asset:write", T2));
  }
}
