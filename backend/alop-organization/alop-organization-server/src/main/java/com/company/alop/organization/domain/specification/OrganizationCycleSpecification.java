package com.company.alop.organization.domain.specification;

import com.company.alop.organization.domain.organizationunit.OrganizationUnit;
import java.util.Map;

/**
 * Specification verifying that setting {@code newParentId} as the parent of {@code orgUnitId}
 * does not introduce a cycle in the organization hierarchy.
 */
public final class OrganizationCycleSpecification {

  private OrganizationCycleSpecification() {
  }

  public static boolean wouldCreateCycle(
      long orgUnitId, Long newParentId, Map<Long, OrganizationUnit> unitsById) {
    if (newParentId == null) {
      return false;
    }
    if (newParentId.longValue() == orgUnitId) {
      return true;
    }
    if (unitsById == null || unitsById.isEmpty()) {
      return false;
    }
    Long cursor = newParentId;
    int guard = unitsById.size() + 1;
    while (cursor != null && guard-- > 0) {
      if (cursor.longValue() == orgUnitId) {
        return true;
      }
      OrganizationUnit parent = unitsById.get(cursor);
      cursor = parent == null ? null : parent.parentId();
    }
    return guard < 0;
  }

  public static boolean wouldCreateCycle(OrganizationUnit unit, OrganizationUnit targetParent) {
    if (unit == null || targetParent == null) {
      return false;
    }
    return unit.id() == targetParent.id() || targetParent.isDescendantOf(unit.path());
  }
}
