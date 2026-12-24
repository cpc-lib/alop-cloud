package com.company.alop.asset.application.command;

public record CreateAssetCommand(
    long tenantId,
    long actorUserId,
    String assetCode,
    String assetName,
    String assetType,
    String ownershipType,
    String operationMode,
    Long managementTeamId) {
  public CreateAssetCommand {
    if (tenantId <= 0 || actorUserId <= 0) throw new IllegalArgumentException("tenantId and actorUserId must be positive");
    if (assetCode == null || assetCode.isBlank()) throw new IllegalArgumentException("assetCode must not be blank");
    if (assetName == null || assetName.isBlank()) throw new IllegalArgumentException("assetName must not be blank");
    if (assetType == null || assetType.isBlank()) throw new IllegalArgumentException("assetType must not be blank");
    if (ownershipType == null || ownershipType.isBlank()) throw new IllegalArgumentException("ownershipType must not be blank");
    if (operationMode == null || operationMode.isBlank()) throw new IllegalArgumentException("operationMode must not be blank");
    assetCode = assetCode.trim();
    assetName = assetName.trim();
    assetType = assetType.trim();
    ownershipType = ownershipType.trim();
    operationMode = operationMode.trim();
  }
}
