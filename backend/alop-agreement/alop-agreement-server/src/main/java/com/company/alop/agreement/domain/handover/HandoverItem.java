package com.company.alop.agreement.domain.handover;

import java.math.BigDecimal;
import java.util.Objects;

/** One handover checklist/meter reading line (move-in/move-out snapshot reference). */
public record HandoverItem(
    long id,
    long tenantId,
    long handoverOrderId,
    String itemType,
    String itemName,
    String beforeValue,
    String afterValue,
    BigDecimal amount,
    Long evidenceFileId) {

  public HandoverItem {
    if (id <= 0 || tenantId <= 0 || handoverOrderId <= 0) {
      throw new IllegalArgumentException("Handover item identifiers must be positive");
    }
    if (itemType == null || itemType.isBlank() || itemName == null || itemName.isBlank()) {
      throw new IllegalArgumentException("itemType and itemName are required");
    }
    Objects.requireNonNull(tenantId, "tenantId must not be null");
  }
}
