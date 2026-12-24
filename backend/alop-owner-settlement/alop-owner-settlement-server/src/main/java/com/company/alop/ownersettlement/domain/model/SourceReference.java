package com.company.alop.ownersettlement.domain.model;

import com.company.alop.ownersettlement.api.enums.SettlementSourceType;
import java.util.Objects;

/** Uniquely identifies the source business record referenced by a settlement item (INV-OS-9). */
public record SourceReference(SettlementSourceType sourceType, String sourceId) {

  public SourceReference {
    if (sourceType == null) {
      throw new OwnerSettlementDomainException(
          OwnerSettlementErrors.OS_ORPHAN_ITEM, false, "sourceType is required for every settlement item");
    }
    if (sourceId == null || sourceId.isBlank()) {
      throw new OwnerSettlementDomainException(
          OwnerSettlementErrors.OS_ORPHAN_ITEM, false, "sourceId is required for every settlement item");
    }
    sourceId = sourceId.trim();
  }

  public String canonicalKey() {
    return sourceType.name() + ":" + sourceId;
  }

  public static SourceReference of(SettlementSourceType type, String id) {
    return new SourceReference(type, id);
  }

  public boolean sameSource(SourceReference other) {
    return Objects.equals(this.sourceType, other.sourceType)
        && Objects.equals(this.sourceId, other.sourceId);
  }
}
