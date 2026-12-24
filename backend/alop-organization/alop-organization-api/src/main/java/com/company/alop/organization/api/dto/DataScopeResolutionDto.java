package com.company.alop.organization.api.dto;

import java.util.List;

/**
 * Resolved organization subtree IDs and active team IDs for row-level DataScope filtering.
 */
public record DataScopeResolutionDto(
    List<Long> allowedOrgIds,
    List<Long> allowedTeamIds) {

  public DataScopeResolutionDto {
    allowedOrgIds = allowedOrgIds == null ? List.of() : List.copyOf(allowedOrgIds);
    allowedTeamIds = allowedTeamIds == null ? List.of() : List.copyOf(allowedTeamIds);
  }
}
