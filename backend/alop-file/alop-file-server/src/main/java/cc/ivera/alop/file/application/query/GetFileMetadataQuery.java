package cc.ivera.alop.file.application.query;

import cc.ivera.alop.file.domain.model.FileErrors;
import cc.ivera.alop.framework.common.error.BusinessException;

/** Query to retrieve tenant-scoped file metadata by identifier. */
public record GetFileMetadataQuery(long tenantId, long fileId) {

  public GetFileMetadataQuery {
    if (tenantId <= 0 || fileId <= 0) {
      throw new BusinessException(FileErrors.INVALID_METADATA);
    }
  }
}
