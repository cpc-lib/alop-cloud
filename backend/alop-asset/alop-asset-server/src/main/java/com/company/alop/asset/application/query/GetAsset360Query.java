package com.company.alop.asset.application.query;

public record GetAsset360Query(long tenantId, long assetId) {
  public GetAsset360Query {
    if (tenantId <= 0 || assetId <= 0) {
      throw new IllegalArgumentException("tenantId and assetId must be positive");
    }
  }
}
