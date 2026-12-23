package com.company.alop.asset.domain.asset;

import com.company.alop.asset.api.enums.AssetStatus;

public final class AssetStateMachine {
  private AssetStateMachine() { }

  public static boolean canTransition(AssetStatus current, AssetStatus target) {
    return switch (current) {
      case DRAFT -> target == AssetStatus.PENDING_APPROVAL;
      case PENDING_APPROVAL -> target == AssetStatus.APPROVED || target == AssetStatus.REJECTED;
      case REJECTED -> target == AssetStatus.DRAFT;
      case APPROVED -> target == AssetStatus.VALUATING;
      case VALUATING -> target == AssetStatus.VALUATED;
      case VALUATED -> target == AssetStatus.OPERATING;
      case OPERATING -> target == AssetStatus.FROZEN || target == AssetStatus.ARCHIVED;
      case FROZEN -> target == AssetStatus.OPERATING;
      case ARCHIVED -> false;
    };
  }
}
