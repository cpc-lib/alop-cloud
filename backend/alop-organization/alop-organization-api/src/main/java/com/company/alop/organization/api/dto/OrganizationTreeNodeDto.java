package com.company.alop.organization.api.dto;

import java.util.List;
import java.util.Objects;

/**
 * Hierarchical tree node projection for {@code ListOrganizationTree}.
 */
public record OrganizationTreeNodeDto(
    OrganizationUnitDto unit,
    List<OrganizationTreeNodeDto> children) {

  public OrganizationTreeNodeDto {
    Objects.requireNonNull(unit, "unit must not be null");
    children = children == null ? List.of() : List.copyOf(children);
  }
}
