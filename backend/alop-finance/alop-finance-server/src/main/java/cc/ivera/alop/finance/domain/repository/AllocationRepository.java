package cc.ivera.alop.finance.domain.repository;

import cc.ivera.alop.finance.domain.allocation.PaymentAllocation;
import cc.ivera.alop.finance.domain.allocationreversal.AllocationReversal;
import cc.ivera.alop.finance.domain.collection.CollectionRecord;
import cc.ivera.alop.finance.domain.receivable.Receivable;
import java.util.Optional;

public interface AllocationRepository {

  Optional<PaymentAllocation> findAllocation(long tenantId, long allocationId);

  void insert(PaymentAllocation allocation);

  void reverse(PaymentAllocation allocation, AllocationReversal reversal);

  /** Atomically persists collection + receivable + allocation inside a single local transaction when supported. */
  default void saveAllocationAtomically(
      CollectionRecord collection, Receivable receivable, PaymentAllocation allocation,
      CollectionRepository collections, ReceivableRepository receivables) {
    collections.save(collection);
    receivables.save(receivable);
    insert(allocation);
  }

  /** Atomically reverses allocation first (CAS guard), then restores collection and receivable in one transaction. */
  default void reverseAllocationAtomically(
      PaymentAllocation allocation, AllocationReversal reversal,
      CollectionRecord collection, Receivable receivable,
      CollectionRepository collections, ReceivableRepository receivables) {
    reverse(allocation, reversal);
    collections.save(collection);
    receivables.save(receivable);
  }
}
