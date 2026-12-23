package com.company.alop.ap.domain.repository;

import com.company.alop.ap.domain.payable.Payable;
import java.util.Optional;

/** Domain port for tenant-scoped Payable persistence and source idempotency. */
public interface PayableRepository {
  Optional<Payable> findById(long tenantId, long payableId);

  Optional<Payable> findBySource(long tenantId, String sourceType, long sourceId);

  boolean save(Payable payable, int expectedVersion);
}
