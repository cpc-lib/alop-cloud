package com.company.alop.ap.infrastructure.persistence.repository;

import com.company.alop.ap.domain.payout.PayoutOrder;
import com.company.alop.ap.domain.repository.PayoutOrderRepository;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Thread-safe, tenant-isolated optimistic-CAS in-memory {@link PayoutOrderRepository}.
 * Because {@link PayoutOrder} does not carry {@code tenantId}, callers using the 2-arg
 * {@link #save(PayoutOrder, int)} should construct this repository bound to a tenant,
 * or invoke {@link #save(long, PayoutOrder, int)} explicitly.
 */
public class InMemoryPayoutOrderRepository implements PayoutOrderRepository {
  private record TenantRequestKey(long tenantId, long requestId) {}

  private record TenantProviderKey(long tenantId, String providerRequestNo) {}

  private final Long boundTenantId;
  private final ConcurrentMap<TenantRequestKey, PayoutOrder> byRequestId = new ConcurrentHashMap<>();
  private final ConcurrentMap<TenantProviderKey, PayoutOrder> byProviderNo = new ConcurrentHashMap<>();
  private final ConcurrentMap<TenantProviderKey, Integer> versions = new ConcurrentHashMap<>();

  public InMemoryPayoutOrderRepository() {
    this.boundTenantId = null;
  }

  public InMemoryPayoutOrderRepository(long boundTenantId) {
    if (boundTenantId <= 0) {
      throw new IllegalArgumentException("boundTenantId must be positive");
    }
    this.boundTenantId = boundTenantId;
  }

  @Override
  public Optional<PayoutOrder> findByRequestId(long tenantId, long requestId) {
    return Optional.ofNullable(byRequestId.get(new TenantRequestKey(tenantId, requestId)));
  }

  @Override
  public Optional<PayoutOrder> findByProviderRequestNo(long tenantId, String providerRequestNo) {
    if (providerRequestNo == null || providerRequestNo.isBlank()) {
      return Optional.empty();
    }
    return Optional.ofNullable(byProviderNo.get(new TenantProviderKey(tenantId, providerRequestNo.trim())));
  }

  @Override
  public boolean save(PayoutOrder payoutOrder, int expectedVersion) {
    if (boundTenantId == null) {
      throw new UnsupportedOperationException(
          "tenantId is required; construct with boundTenantId or use save(tenantId, payoutOrder, expectedVersion)");
    }
    return save(boundTenantId, payoutOrder, expectedVersion);
  }

  public synchronized boolean save(long tenantId, PayoutOrder payoutOrder, int expectedVersion) {
    Objects.requireNonNull(payoutOrder, "payoutOrder must not be null");
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    TenantProviderKey providerKey = new TenantProviderKey(tenantId, payoutOrder.providerRequestNo());
    TenantRequestKey requestKey = new TenantRequestKey(tenantId, payoutOrder.requestId());
    Integer currentVersion = versions.get(providerKey);
    if (currentVersion == null) {
      if (expectedVersion != 0) {
        return false;
      }
      byProviderNo.put(providerKey, payoutOrder);
      byRequestId.put(requestKey, payoutOrder);
      versions.put(providerKey, payoutOrder.version());
      return true;
    }
    if (currentVersion != expectedVersion) {
      return false;
    }
    byProviderNo.put(providerKey, payoutOrder);
    byRequestId.put(requestKey, payoutOrder);
    versions.put(providerKey, payoutOrder.version());
    return true;
  }
}
