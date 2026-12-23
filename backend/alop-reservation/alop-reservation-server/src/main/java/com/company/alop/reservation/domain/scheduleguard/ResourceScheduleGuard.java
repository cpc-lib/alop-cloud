package com.company.alop.reservation.domain.scheduleguard;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;

public final class ResourceScheduleGuard {

  private final long tenantId;
  private final long resourceUnitId;
  private long scheduleVersion;

  public ResourceScheduleGuard(long tenantId, long resourceUnitId, long scheduleVersion) {
    if (tenantId <= 0 || resourceUnitId <= 0 || scheduleVersion < 0) {
      throw new IllegalArgumentException("guard values are invalid");
    }
    this.tenantId = tenantId;
    this.resourceUnitId = resourceUnitId;
    this.scheduleVersion = scheduleVersion;
  }

  public void claim(long expectedVersion) {
    if (expectedVersion != scheduleVersion) {
      throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
    }
    scheduleVersion++;
  }

  public long tenantId() { return tenantId; }
  public long resourceUnitId() { return resourceUnitId; }
  public long scheduleVersion() { return scheduleVersion; }
}
