package com.company.alop.operations.domain.policy;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.operations.domain.model.OperationsErrors;

/** Maintenance must never silently break an active lease without explicit approval. */
public final class MaintenanceLeasePolicy {

  private MaintenanceLeasePolicy() {}

  public static void assertLeaseSafe(boolean activeLeaseExists, boolean leaseImpactApproved) {
    if (activeLeaseExists && !leaseImpactApproved) {
      throw new BusinessException(OperationsErrors.LEASE_PROTECTED);
    }
  }
}
