package com.company.alop.file.domain.quota;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;

/** Tenant storage quota value/aggregate enforcing optimistic-locked byte reservation. */
public record TenantStorageQuota(
    long tenantId,
    long maxStorageBytes,
    long usedStorageBytes,
    int version) {

  public TenantStorageQuota {
    if (tenantId <= 0 || maxStorageBytes < 0 || usedStorageBytes < 0 || version < 0) {
      throw new IllegalArgumentException("Invalid tenant storage quota values");
    }
  }

  public long remainingBytes() {
    return Math.max(0L, maxStorageBytes - usedStorageBytes);
  }

  public boolean canReserve(long additionalBytes) {
    if (additionalBytes <= 0) {
      return false;
    }
    return usedStorageBytes <= maxStorageBytes && additionalBytes <= (maxStorageBytes - usedStorageBytes);
  }

  public TenantStorageQuota reserve(long additionalBytes) {
    if (additionalBytes <= 0) {
      throw new IllegalArgumentException("additionalBytes must be positive");
    }
    if (!canReserve(additionalBytes)) {
      throw new BusinessException(CommonErrors.TENANT_QUOTA_EXCEEDED);
    }
    return new TenantStorageQuota(tenantId, maxStorageBytes, usedStorageBytes + additionalBytes, version + 1);
  }
}
