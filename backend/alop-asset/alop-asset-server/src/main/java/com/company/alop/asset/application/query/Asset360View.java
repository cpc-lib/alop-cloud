package com.company.alop.asset.application.query;

import java.util.List;

public record Asset360View(
    long id,
    long tenantId,
    String assetCode,
    String assetName,
    String assetType,
    String ownershipType,
    String operationMode,
    String status,
    Long managementTeamId,
    int version,
    List<ResourceSummaryView> resources) {
  public Asset360View {
    resources = resources == null ? List.of() : List.copyOf(resources);
  }
}
