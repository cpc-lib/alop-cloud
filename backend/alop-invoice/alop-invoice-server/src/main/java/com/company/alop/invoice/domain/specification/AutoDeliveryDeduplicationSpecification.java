package com.company.alop.invoice.domain.specification;

import java.util.Set;

/** Specification ensuring duplicate {@code InvoiceIssued} events never trigger duplicate auto emails. */
public final class AutoDeliveryDeduplicationSpecification {

  public boolean isDuplicate(String dedupKey, Set<String> existingDedupKeys) {
    if (dedupKey == null || dedupKey.isBlank() || existingDedupKeys == null) {
      return false;
    }
    return existingDedupKeys.contains(dedupKey);
  }
}
