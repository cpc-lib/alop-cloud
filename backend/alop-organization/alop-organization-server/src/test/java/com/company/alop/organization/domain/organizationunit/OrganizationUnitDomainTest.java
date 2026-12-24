package com.company.alop.organization.domain.organizationunit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.organization.api.dto.OrganizationTreeNodeDto;
import com.company.alop.organization.api.enums.OrganizationStatus;
import com.company.alop.organization.api.enums.OrganizationUnitType;
import com.company.alop.organization.domain.model.OrganizationDomainException;
import com.company.alop.organization.domain.model.OrganizationErrorCode;
import com.company.alop.organization.domain.service.OrganizationHierarchyDomainService;
import com.company.alop.organization.domain.specification.OrganizationCycleSpecification;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class OrganizationUnitDomainTest {

  private final OrganizationHierarchyDomainService hierarchyService = new OrganizationHierarchyDomainService();

  @Test
  void buildsHierarchyAndPreventsCyclesWhenReparenting() {
    OrganizationUnit hq = OrganizationUnit.createRoot(1L, 10L, "HQ", "Headquarters", OrganizationUnitType.COMPANY);
    OrganizationUnit east = OrganizationUnit.createChild(2L, hq, "EAST", "East", OrganizationUnitType.REGION);
    OrganizationUnit shanghai = OrganizationUnit.createChild(3L, east, "SH", "Shanghai", OrganizationUnitType.BRANCH);
    OrganizationUnit west = OrganizationUnit.createChild(4L, hq, "WEST", "West", OrganizationUnitType.REGION);

    assertEquals("/1/2/3", shanghai.path());
    assertEquals(3, shanghai.levelNo());
    assertTrue(shanghai.isDescendantOf(hq.path()));
    assertFalse(west.isDescendantOf(east.path()));

    // Self-parenting cycle
    OrganizationDomainException selfEx = assertThrows(
        OrganizationDomainException.class, () -> east.moveToParent(east));
    assertEquals(OrganizationErrorCode.ORG_CYCLE_DETECTED, selfEx.errorCode());

    // Moving ancestor under descendant creates cycle
    assertTrue(OrganizationCycleSpecification.wouldCreateCycle(
        hq.id(), shanghai.id(), Map.of(1L, hq, 2L, east, 3L, shanghai, 4L, west)));
    OrganizationDomainException descEx = assertThrows(
        OrganizationDomainException.class,
        () -> hierarchyService.moveUnit(east, shanghai, List.of(shanghai), Instant.parse("2026-12-20T00:00:00Z")));
    assertEquals(OrganizationErrorCode.ORG_CYCLE_DETECTED, descEx.errorCode());

    // Valid reparenting rebases descendant paths and levels
    var moveResult = hierarchyService.moveUnit(
        east, west, List.of(hq, east, shanghai, west), Instant.parse("2026-12-20T01:00:00Z"));
    assertEquals(west.id(), moveResult.movedUnit().parentId());
    assertEquals("/1/4/2", east.path());
    assertEquals(3, east.levelNo());
    assertEquals("/1/4/2/3", shanghai.path());
    assertEquals(4, shanghai.levelNo());
    assertEquals(1, moveResult.rebasedDescendants().size());
    assertEquals(hq.id(), moveResult.event().previousParentId());
    assertEquals(west.id(), moveResult.event().newParentId());
  }

  @Test
  void rejectsCrossTenantMovesAndTreeMixing() {
    OrganizationUnit tenantA = OrganizationUnit.createRoot(1L, 10L, "A", "Tenant A", OrganizationUnitType.COMPANY);
    OrganizationUnit tenantB = OrganizationUnit.createRoot(2L, 20L, "B", "Tenant B", OrganizationUnitType.COMPANY);

    OrganizationDomainException moveEx = assertThrows(
        OrganizationDomainException.class, () -> tenantA.moveToParent(tenantB));
    assertEquals(OrganizationErrorCode.ORG_CROSS_TENANT_FORBIDDEN, moveEx.errorCode());

    OrganizationDomainException treeEx = assertThrows(
        OrganizationDomainException.class, () -> OrganizationTreeBuilder.buildTree(10L, List.of(tenantA, tenantB)));
    assertEquals(OrganizationErrorCode.ORG_CROSS_TENANT_FORBIDDEN, treeEx.errorCode());
  }

  @Test
  void buildsNestedTreeAndEnforcesLifecycleTransitions() {
    OrganizationUnit hq = OrganizationUnit.createRoot(1L, 10L, "HQ", "HQ", OrganizationUnitType.COMPANY);
    OrganizationUnit dept = OrganizationUnit.createChild(2L, hq, "D1", "Ops", OrganizationUnitType.DEPARTMENT);

    List<OrganizationTreeNodeDto> tree = OrganizationTreeBuilder.buildTree(10L, List.of(dept, hq));
    assertEquals(1, tree.size());
    assertEquals(hq.id(), tree.get(0).unit().id());
    assertEquals(1, tree.get(0).children().size());
    assertEquals(dept.id(), tree.get(0).children().get(0).unit().id());

    dept.deactivate();
    assertEquals(OrganizationStatus.INACTIVE, dept.status());
    assertThrows(OrganizationDomainException.class, dept::deactivate);
    dept.activate();
    assertEquals(OrganizationStatus.ACTIVE, dept.status());
    dept.archive();
    assertEquals(OrganizationStatus.ARCHIVED, dept.status());
    assertThrows(OrganizationDomainException.class, () -> dept.moveToParent(null));
  }

  @Test
  void detectsCycleInTreeBuilderWhenUnitsReferenceEachOther() {
    OrganizationUnit u1 = new OrganizationUnit(
        1L, 10L, 2L, "U1", "Unit 1", OrganizationUnitType.DEPARTMENT, "/2/1", 2, OrganizationStatus.ACTIVE);
    OrganizationUnit u2 = new OrganizationUnit(
        2L, 10L, 1L, "U2", "Unit 2", OrganizationUnitType.DEPARTMENT, "/1/2", 2, OrganizationStatus.ACTIVE);

    OrganizationDomainException ex = assertThrows(
        OrganizationDomainException.class, () -> OrganizationTreeBuilder.buildTree(10L, List.of(u1, u2)));
    assertEquals(OrganizationErrorCode.ORG_CYCLE_DETECTED, ex.errorCode());
  }
}
