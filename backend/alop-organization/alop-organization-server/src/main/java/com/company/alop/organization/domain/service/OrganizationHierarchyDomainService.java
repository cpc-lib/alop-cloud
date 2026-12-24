package com.company.alop.organization.domain.service;

import com.company.alop.organization.api.enums.OrganizationUnitType;
import com.company.alop.organization.domain.event.OrganizationUnitMovedDomainEvent;
import com.company.alop.organization.domain.model.OrganizationDomainException;
import com.company.alop.organization.domain.model.OrganizationErrorCode;
import com.company.alop.organization.domain.organizationunit.OrganizationUnit;
import com.company.alop.organization.domain.specification.CrossTenantAccessSpecification;
import com.company.alop.organization.domain.specification.OrganizationCycleSpecification;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Domain service coordinating hierarchy creation, reparenting with cycle prevention,
 * and materialized path rebasing for descendants.
 */
public class OrganizationHierarchyDomainService {

  public record MoveResult(
      OrganizationUnit movedUnit,
      List<OrganizationUnit> rebasedDescendants,
      OrganizationUnitMovedDomainEvent event) {
  }

  public OrganizationUnit createUnit(
      long id,
      long tenantId,
      OrganizationUnit parent,
      String orgCode,
      String orgName,
      OrganizationUnitType orgType) {
    if (parent == null) {
      return OrganizationUnit.createRoot(id, tenantId, orgCode, orgName, orgType);
    }
    CrossTenantAccessSpecification.requireSameTenant(
        tenantId, parent.tenantId(), OrganizationErrorCode.ORG_CROSS_TENANT_FORBIDDEN);
    return OrganizationUnit.createChild(id, parent, orgCode, orgName, orgType);
  }

  public MoveResult moveUnit(
      OrganizationUnit unit,
      OrganizationUnit newParent,
      List<OrganizationUnit> descendants,
      Instant occurredAt) {
    Objects.requireNonNull(unit, "unit must not be null");
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    if (newParent != null) {
      CrossTenantAccessSpecification.requireSameTenant(
          unit.tenantId(), newParent.tenantId(), OrganizationErrorCode.ORG_CROSS_TENANT_FORBIDDEN);
      if (OrganizationCycleSpecification.wouldCreateCycle(unit, newParent)) {
        throw new OrganizationDomainException(
            OrganizationErrorCode.ORG_CYCLE_DETECTED,
            "Cannot move organization unit under itself or its descendant");
      }
    }
    Long previousParentId = unit.parentId();
    String oldPath = unit.path();
    int oldLevel = unit.levelNo();

    unit.moveToParent(newParent);
    int levelDelta = unit.levelNo() - oldLevel;

    List<OrganizationUnit> rebased = descendants == null ? List.of() : descendants.stream()
        .filter(d -> d.tenantId() == unit.tenantId() && d.isDescendantOf(oldPath))
        .peek(d -> d.rebasePath(oldPath, unit.path(), levelDelta))
        .toList();

    OrganizationUnitMovedDomainEvent event = new OrganizationUnitMovedDomainEvent(
        unit.tenantId(), unit.id(), previousParentId, unit.parentId(), occurredAt);
    return new MoveResult(unit, rebased, event);
  }
}
