package com.company.alop.asset.infrastructure.persistence.entity;

public record AssetEntity(
    long id,
    long tenantId,
    String assetCode,
    String assetName,
    String assetType,
    String ownershipType,
    String operationMode,
    String status,
    Long managementTeamId,
    int version) {
}
