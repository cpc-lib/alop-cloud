package com.company.alop.finance.support;

import com.company.alop.finance.api.enums.AllocationStatus;
import com.company.alop.finance.domain.allocation.PaymentAllocation;
import com.company.alop.finance.domain.allocationreversal.AllocationReversal;
import com.company.alop.finance.domain.collection.CollectionRecord;
import com.company.alop.finance.domain.receivable.Receivable;
import com.company.alop.finance.domain.reconciliation.ReconciliationBatch;
import com.company.alop.finance.domain.refundreservation.RefundAmountReservation;
import com.company.alop.finance.domain.repository.AllocationRepository;
import com.company.alop.finance.domain.repository.CollectionRepository;
import com.company.alop.finance.domain.repository.ReceivableRepository;
import com.company.alop.finance.domain.repository.ReconciliationRepository;
import com.company.alop.finance.domain.repository.RefundReservationRepository;
import com.company.alop.finance.domain.repository.SecurityDepositRepository;
import com.company.alop.finance.domain.repository.UnidentifiedCollectionRepository;
import com.company.alop.finance.domain.securitydeposit.SecurityDepositAccount;
import com.company.alop.finance.domain.unidentifiedcollection.UnidentifiedCollection;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Shared in-memory repository fixture for finance application and controller tests. */
public class InMemoryFinanceRepository implements ReceivableRepository, CollectionRepository,
    AllocationRepository, RefundReservationRepository, SecurityDepositRepository,
    UnidentifiedCollectionRepository, ReconciliationRepository {

  public final Map<String, Receivable> receivables = new HashMap<>();
  public final Map<String, CollectionRecord> collections = new HashMap<>();
  public final Map<String, PaymentAllocation> allocations = new HashMap<>();
  public final Map<String, RefundAmountReservation> refunds = new HashMap<>();
  public final Map<String, SecurityDepositAccount> deposits = new HashMap<>();
  public final Map<String, UnidentifiedCollection> unidentified = new HashMap<>();
  public final Map<String, ReconciliationBatch> batches = new HashMap<>();
  public final List<AllocationReversal> reversals = new ArrayList<>();

  private static String key(long tenantId, long id) {
    return tenantId + ":" + id;
  }

  @Override
  public Optional<Receivable> findReceivable(long tenantId, long receivableId) {
    return Optional.ofNullable(receivables.get(key(tenantId, receivableId)));
  }

  @Override
  public List<Receivable> findReceivablesByCustomer(long tenantId, long customerId) {
    return receivables.values().stream()
        .filter(r -> r.tenantId == tenantId && r.customerId == customerId).toList();
  }

  @Override
  public void save(Receivable receivable) {
    receivables.put(key(receivable.tenantId, receivable.id), receivable);
  }

  @Override
  public Optional<CollectionRecord> findCollection(long tenantId, long collectionId) {
    return Optional.ofNullable(collections.get(key(tenantId, collectionId)));
  }

  @Override
  public List<CollectionRecord> findCollectionsByCustomer(long tenantId, long customerId) {
    return collections.values().stream()
        .filter(c -> c.tenantId == tenantId && c.customerId == customerId).toList();
  }

  @Override
  public void save(CollectionRecord collection) {
    collections.put(key(collection.tenantId, collection.id), collection);
  }

  @Override
  public Optional<PaymentAllocation> findAllocation(long tenantId, long allocationId) {
    return Optional.ofNullable(allocations.get(key(tenantId, allocationId)));
  }

  @Override
  public void insert(PaymentAllocation allocation) {
    allocations.put(key(allocation.tenantId, allocation.id), allocation);
  }

  @Override
  public void reverse(PaymentAllocation allocation, AllocationReversal reversal) {
    allocation.status = AllocationStatus.REVERSED;
    allocations.put(key(allocation.tenantId, allocation.id), allocation);
    reversals.add(reversal);
  }

  @Override
  public Optional<RefundAmountReservation> findByNo(long tenantId, String reservationNo) {
    return refunds.values().stream()
        .filter(r -> r.tenantId == tenantId && r.reservationNo.equals(reservationNo))
        .findFirst();
  }

  @Override
  public Optional<RefundAmountReservation> findByRequestId(long tenantId, String refundRequestId) {
    return refunds.values().stream()
        .filter(r -> r.tenantId == tenantId && r.refundRequestId.equals(refundRequestId))
        .findFirst();
  }

  @Override
  public void save(RefundAmountReservation reservation) {
    refunds.put(key(reservation.tenantId, reservation.id), reservation);
  }

  @Override
  public Optional<SecurityDepositAccount> findDeposit(long tenantId, long accountId) {
    return Optional.ofNullable(deposits.get(key(tenantId, accountId)));
  }

  @Override
  public Optional<SecurityDepositAccount> findDepositByAgreement(long tenantId, long agreementId) {
    return deposits.values().stream()
        .filter(d -> d.tenantId == tenantId && d.agreementId == agreementId).findFirst();
  }

  @Override
  public void save(SecurityDepositAccount account) {
    deposits.put(key(account.tenantId, account.id), account);
  }

  @Override
  public Optional<UnidentifiedCollection> findUnidentified(long tenantId, long id) {
    return Optional.ofNullable(unidentified.get(key(tenantId, id)));
  }

  @Override
  public void save(UnidentifiedCollection collection) {
    unidentified.put(key(collection.tenantId, collection.id), collection);
  }

  @Override
  public Optional<ReconciliationBatch> findBatch(long tenantId, long batchId) {
    return Optional.ofNullable(batches.get(key(tenantId, batchId)));
  }

  @Override
  public void save(ReconciliationBatch batch) {
    batches.put(key(batch.tenantId, batch.id), batch);
  }
}
