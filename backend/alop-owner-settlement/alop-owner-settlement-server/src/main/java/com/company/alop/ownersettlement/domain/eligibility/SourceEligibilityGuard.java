package com.company.alop.ownersettlement.domain.eligibility;

import com.company.alop.ownersettlement.domain.model.OwnerSettlementDomainException;
import com.company.alop.ownersettlement.domain.model.OwnerSettlementErrors;
import com.company.alop.ownersettlement.domain.model.SourceReference;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Global consumed-source guard per tenant and owner (INV-OS-1).
 * Prevents the same {@code (sourceType, sourceId)} from being settled twice across batches.
 */
public final class SourceEligibilityGuard {

  private final Set<String> consumedKeys = new HashSet<>();

  public SourceEligibilityGuard() {}

  public SourceEligibilityGuard(Set<String> existingKeys) {
    if (existingKeys != null) {
      consumedKeys.addAll(existingKeys);
    }
  }

  public boolean isConsumed(long tenantId, long ownerId, SourceReference source) {
    return consumedKeys.contains(key(tenantId, ownerId, source));
  }

  public void reserveOrThrow(long tenantId, long ownerId, SourceReference source) {
    String k = key(tenantId, ownerId, source);
    if (!consumedKeys.add(k)) {
      throw new OwnerSettlementDomainException(
          OwnerSettlementErrors.OS_SOURCE_ALREADY_CONSUMED,
          false,
          "Source already consumed for owner " + ownerId + ": " + source.canonicalKey());
    }
  }

  public static String key(long tenantId, long ownerId, SourceReference source) {
    Objects.requireNonNull(source, "source must not be null");
    return tenantId + ":" + ownerId + ":" + source.canonicalKey();
  }
}
