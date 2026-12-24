package com.company.alop.organization.domain.organizationunit;

import com.company.alop.organization.api.dto.OrganizationTreeNodeDto;
import com.company.alop.organization.api.dto.OrganizationUnitDto;
import com.company.alop.organization.domain.model.OrganizationDomainException;
import com.company.alop.organization.domain.model.OrganizationErrorCode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure domain builder that converts flat tenant organization units into a validated hierarchy.
 */
public final class OrganizationTreeBuilder {

  private OrganizationTreeBuilder() {
  }

  public static List<OrganizationTreeNodeDto> buildTree(long tenantId, List<OrganizationUnit> units) {
    if (tenantId <= 0) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_CROSS_TENANT_FORBIDDEN, "tenantId must be positive");
    }
    if (units == null || units.isEmpty()) {
      return List.of();
    }

    Map<Long, OrganizationUnit> byId = new HashMap<>();
    Map<Long, List<OrganizationUnit>> childrenByParent = new HashMap<>();
    List<OrganizationUnit> roots = new ArrayList<>();

    for (OrganizationUnit unit : units) {
      if (unit.tenantId() != tenantId) {
        throw new OrganizationDomainException(
            OrganizationErrorCode.ORG_CROSS_TENANT_FORBIDDEN,
            "Organization unit belongs to another tenant");
      }
      byId.put(unit.id(), unit);
    }

    for (OrganizationUnit unit : units) {
      if (unit.parentId() == null || !byId.containsKey(unit.parentId())) {
        roots.add(unit);
      } else {
        childrenByParent.computeIfAbsent(unit.parentId(), ignored -> new ArrayList<>()).add(unit);
      }
    }

    Comparator<OrganizationUnit> order = Comparator.comparingInt(OrganizationUnit::levelNo)
        .thenComparingLong(OrganizationUnit::id);
    roots.sort(order);
    Set<Long> visited = new HashSet<>();
    List<OrganizationTreeNodeDto> result = new ArrayList<>(roots.size());
    for (OrganizationUnit root : roots) {
      result.add(buildNode(root, childrenByParent, order, new HashSet<>(), visited));
    }
    if (visited.size() != byId.size()) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_CYCLE_DETECTED,
          "Organization hierarchy contains a cycle");
    }
    return List.copyOf(result);
  }

  private static OrganizationTreeNodeDto buildNode(
      OrganizationUnit current,
      Map<Long, List<OrganizationUnit>> childrenByParent,
      Comparator<OrganizationUnit> order,
      Set<Long> activeStack,
      Set<Long> visited) {
    if (!activeStack.add(current.id())) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_CYCLE_DETECTED,
          "Cycle detected at organization unit " + current.id());
    }
    visited.add(current.id());
    List<OrganizationUnit> children = childrenByParent.getOrDefault(current.id(), List.of());
    List<OrganizationUnit> sorted = new ArrayList<>(children);
    sorted.sort(order);
    List<OrganizationTreeNodeDto> childNodes = new ArrayList<>(sorted.size());
    for (OrganizationUnit child : sorted) {
      childNodes.add(buildNode(child, childrenByParent, order, activeStack, visited));
    }
    activeStack.remove(current.id());
    return new OrganizationTreeNodeDto(toDto(current), childNodes);
  }

  private static OrganizationUnitDto toDto(OrganizationUnit unit) {
    return new OrganizationUnitDto(
        unit.id(),
        unit.tenantId(),
        unit.parentId(),
        unit.orgCode(),
        unit.orgName(),
        unit.orgType().name(),
        unit.path(),
        unit.levelNo(),
        unit.status().name());
  }
}
