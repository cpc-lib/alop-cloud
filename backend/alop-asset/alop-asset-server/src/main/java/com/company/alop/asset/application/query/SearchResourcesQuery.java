package com.company.alop.asset.application.query;

public record SearchResourcesQuery(
    long tenantId,
    Long assetId,
    String resourceType,
    Boolean rentableOnly,
    Boolean sellableOnly,
    String keyword) {
  public SearchResourcesQuery {
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    if (assetId != null && assetId <= 0) {
      throw new IllegalArgumentException("assetId must be positive");
    }
    resourceType = resourceType == null || resourceType.isBlank() ? null : resourceType.trim();
    keyword = keyword == null || keyword.isBlank() ? null : keyword.trim();
  }
}
