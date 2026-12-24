package com.company.alop.ap.infrastructure.persistence.repository;

import com.company.alop.ap.api.enums.PaymentRequestStatus;
import com.company.alop.ap.domain.paymentrequest.PaymentRequest;
import com.company.alop.ap.domain.repository.PaymentRequestRepository;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Thread-safe, tenant-isolated optimistic-CAS in-memory {@link PaymentRequestRepository}
 * enforcing active-request overlap detection per payable.
 */
public class InMemoryPaymentRequestRepository implements PaymentRequestRepository {
  private record TenantRequestKey(long tenantId, long requestId) {}

  private final ConcurrentMap<TenantRequestKey, PaymentRequest> byId = new ConcurrentHashMap<>();
  private final ConcurrentMap<TenantRequestKey, Integer> versions = new ConcurrentHashMap<>();

  @Override
  public Optional<PaymentRequest> findById(long tenantId, long requestId) {
    return Optional.ofNullable(byId.get(new TenantRequestKey(tenantId, requestId)));
  }

  @Override
  public boolean hasActiveRequestForPayable(long tenantId, long payableId) {
    return byId.values().stream()
        .filter(r -> r.tenantId() == tenantId)
        .filter(r -> isActive(r.status()))
        .anyMatch(r -> r.items().stream().anyMatch(item -> item.payableId() == payableId));
  }

  @Override
  public synchronized boolean save(PaymentRequest request, int expectedVersion) {
    Objects.requireNonNull(request, "request must not be null");
    TenantRequestKey key = new TenantRequestKey(request.tenantId(), request.id());
    Integer currentVersion = versions.get(key);
    if (currentVersion == null) {
      if (expectedVersion != 0) {
        return false;
      }
      byId.put(key, request);
      versions.put(key, request.version());
      return true;
    }
    if (currentVersion != expectedVersion) {
      return false;
    }
    byId.put(key, request);
    versions.put(key, request.version());
    return true;
  }

  private static boolean isActive(PaymentRequestStatus status) {
    return status == PaymentRequestStatus.PENDING_APPROVAL
        || status == PaymentRequestStatus.APPROVED
        || status == PaymentRequestStatus.PROCESSING
        || status == PaymentRequestStatus.UNKNOWN;
  }
}
