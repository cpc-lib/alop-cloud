package com.company.alop.file.application.query;

import com.company.alop.file.domain.model.FileErrors;
import com.company.alop.framework.common.error.BusinessException;

/** Query to list all file bindings attached to a business entity within a tenant. */
public record ListFileBindingsQuery(long tenantId, String businessType, long businessId) {

  public ListFileBindingsQuery {
    if (tenantId <= 0 || businessId <= 0 || businessType == null || businessType.isBlank()) {
      throw new BusinessException(FileErrors.INVALID_METADATA);
    }
    businessType = businessType.trim();
  }
}
