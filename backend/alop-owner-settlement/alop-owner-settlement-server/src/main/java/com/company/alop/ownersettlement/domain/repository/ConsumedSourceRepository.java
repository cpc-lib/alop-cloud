package com.company.alop.ownersettlement.domain.repository;

import com.company.alop.ownersettlement.domain.model.SourceReference;
import java.util.Set;

/** Persistent consumed-source guard enforcing INV-OS-1 per tenant and owner. */
public interface ConsumedSourceRepository {
  boolean isConsumed(long tenantId, long ownerId, SourceReference source);
  boolean tryReserve(long tenantId, long ownerId, SourceReference source, long batchId);
  Set<String> findConsumedKeys(long tenantId, long ownerId);
}
