package com.company.alop.asset.application.command;

public record CreateSpaceCommand(
    long tenantId,
    long assetId,
    Long parentSpaceId,
    String spaceCode,
    String spaceName,
    String spaceType) {
  public CreateSpaceCommand {
    if (tenantId <= 0 || assetId <= 0) throw new IllegalArgumentException("tenantId and assetId must be positive");
    if (parentSpaceId != null && parentSpaceId <= 0) throw new IllegalArgumentException("parentSpaceId must be positive");
    if (spaceCode == null || spaceCode.isBlank()) throw new IllegalArgumentException("spaceCode must not be blank");
    if (spaceName == null || spaceName.isBlank()) throw new IllegalArgumentException("spaceName must not be blank");
    if (spaceType == null || spaceType.isBlank()) throw new IllegalArgumentException("spaceType must not be blank");
    spaceCode = spaceCode.trim();
    spaceName = spaceName.trim();
    spaceType = spaceType.trim();
  }
}
