package com.company.alop.asset.api.dto;

public record CreateAssetRequest(
    String assetCode, String assetName, String assetType,
    String ownershipType, String operationMode, Long managementTeamId) {
}
