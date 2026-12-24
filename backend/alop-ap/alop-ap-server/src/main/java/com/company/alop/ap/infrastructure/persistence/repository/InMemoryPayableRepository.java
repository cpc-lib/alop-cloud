package com.company.alop.ap.infrastructure.persistence.repository;

import com.company.alop.ap.domain.payable.Payable;
import com.company.alop.ap.domain.repository.PayableRepository;
import com.company.alop.ap.domain.service.PayableSourceKey;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Thread-safe, tenant-isolated optimistic-CAS in-memory {@link PayableRepository}
 * enforcing source-keyed idempotency ({@code tenantId + sourceType + sourceId}).
 */
public class InMemoryPayableRepository implements PayableRepository {
  private record TenantPayableKey(long tenantId, long payableId) {}

  private final ConcurrentMap<TenantPayableKey, Payable> byId = new ConcurrentHashMap<>();
  private final ConcurrentMap<TenantPayableKey, Integer> versions = new ConcurrentHashMap<>();
  private final ConcurrentMap<PayableSourceKey, TenantPayableKey> bySource = new ConcurrentHashMap<>();

  @Override
  public Optional<Payable> findById(long tenantId, long payableId) {
    return Optional.ofNullable(byId.get(new TenantPayableKey(tenantId, payableId)));
  }

  @Override
  public Optional<Payable> findBySource(long tenantId, String sourceType, long sourceId) {
    TenantPayableKey key = bySource.get(new PayableSourceKey(tenantId, sourceType, sourceId));
    return key == null ? Optional.empty() : Optional.ofNullable(byId.get(key));
  }

  @Override
  public synchronized boolean save(Payable payable, int expectedVersion) {
    Objects.requireNonNull(payable, "payable must not be null");
    TenantPayableKey key = new TenantPayableKey(payable.tenantId(), payable.id());
    PayableSourceKey sourceKey = new PayableSourceKey(
        payable.tenantId(), payable.sourceType(), payable.sourceId());
    Integer currentVersion = versions.get(key);
    if (currentVersion == null) {
      if (expectedVersion != 0) {
        return false;
      }
      TenantPayableKey existingSource = bySource.get(sourceKey);
      if (existingSource != null && !existingSource.equals(key)) {
        return false;
      }
      byId.put(key, payable);
      versions.put(key, payable.version());
      bySource.put(sourceKey, key);
      return true;
    }
    if (currentVersion != expectedVersion) {
      return false;
    }
    byId.put(key, payable);
    versions.put(key, payable.version());
    bySource.put(sourceKey, key);
    return true;
  }
}
