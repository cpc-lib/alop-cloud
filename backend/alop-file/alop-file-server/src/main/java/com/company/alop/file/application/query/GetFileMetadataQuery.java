package com.company.alop.file.application.query;

import com.company.alop.file.domain.model.FileErrors;
import com.company.alop.framework.common.error.BusinessException;

/** Query to retrieve tenant-scoped file metadata by identifier. */
public record GetFileMetadataQuery(long tenantId, long fileId) {

  public GetFileMetadataQuery {
    if (tenantId <= 0 || fileId <= 0) {
      throw new BusinessException(FileErrors.INVALID_METADATA);
    }
  }
}
