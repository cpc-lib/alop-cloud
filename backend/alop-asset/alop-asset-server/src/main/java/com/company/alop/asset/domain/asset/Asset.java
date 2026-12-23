package com.company.alop.asset.domain.asset;

import com.company.alop.asset.api.enums.AssetStatus;
import java.util.Objects;

public final class Asset {
  private final long id;
  private final long tenantId;
  private final String code;
  private final String name;
  private AssetStatus status;
  private int version;

  private Asset(long id, long tenantId, String code, String name) {
    if (id <= 0 || tenantId <= 0) throw new IllegalArgumentException("identifiers must be positive");
    this.id = id;
    this.tenantId = tenantId;
    this.code = required(code, "code");
    this.name = required(name, "name");
    this.status = AssetStatus.DRAFT;
  }

  public static Asset draft(long id, long tenantId, String code, String name) {
    return new Asset(id, tenantId, code, name);
  }

  public void submit() { transition(AssetStatus.PENDING_APPROVAL); }
  public void approve() { transition(AssetStatus.APPROVED); }
  public void reject() { transition(AssetStatus.REJECTED); }
  public void edit() { transition(AssetStatus.DRAFT); }
  public void startValuation() { transition(AssetStatus.VALUATING); }
  public void completeValuation() { transition(AssetStatus.VALUATED); }
  public void activate() { transition(AssetStatus.OPERATING); }
  public void freeze() { transition(AssetStatus.FROZEN); }
  public void unfreeze() { transition(AssetStatus.OPERATING); }
  public void archive() { transition(AssetStatus.ARCHIVED); }

  private void transition(AssetStatus target) {
    if (!AssetStateMachine.canTransition(status, target)) {
      throw new IllegalStateException("INVALID_ASSET_STATE_TRANSITION");
    }
    status = target;
    version++;
  }

  private static String required(String value, String field) {
    if (value == null || value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
    return value.trim();
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public String code() { return code; }
  public String name() { return name; }
  public AssetStatus status() { return status; }
  public int version() { return version; }
}
