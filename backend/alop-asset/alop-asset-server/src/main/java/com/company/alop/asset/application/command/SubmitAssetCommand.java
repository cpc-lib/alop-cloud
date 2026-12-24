package com.company.alop.asset.application.command;

public record SubmitAssetCommand(long tenantId, long assetId, int expectedVersion, long actorUserId) {
  public SubmitAssetCommand {
    if (tenantId <= 0 || assetId <= 0 || actorUserId <= 0) {
      throw new IllegalArgumentException("identifiers must be positive");
    }
    if (expectedVersion < 0) {
      throw new IllegalArgumentException("expectedVersion must not be negative");
    }
  }
}
