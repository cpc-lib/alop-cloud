package cc.ivera.alop.file.domain.repository;

import cc.ivera.alop.file.domain.quota.TenantStorageQuota;
import java.util.Optional;

/** Pure domain repository port for optimistic-locked {@link TenantStorageQuota} records. */
public interface TenantStorageQuotaRepository {

  Optional<TenantStorageQuota> findByTenantId(long tenantId);

  boolean consumeCas(long tenantId, long sizeBytes, int expectedVersion);
}
