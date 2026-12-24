package com.company.alop.file.domain.specification;

import com.company.alop.file.domain.metadata.FileMetadata;
import com.company.alop.file.domain.model.FileErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.util.Objects;

/** Specification validating tenant-scoped upload eligibility and optional single-file size limits. */
public final class FileUploadSpecification {

  public static final long DEFAULT_MAX_FILE_SIZE_BYTES = 100L * 1024L * 1024L;

  private final long maxSingleFileBytes;

  public FileUploadSpecification() {
    this(DEFAULT_MAX_FILE_SIZE_BYTES);
  }

  public FileUploadSpecification(long maxSingleFileBytes) {
    if (maxSingleFileBytes <= 0) {
      throw new IllegalArgumentException("maxSingleFileBytes must be positive");
    }
    this.maxSingleFileBytes = maxSingleFileBytes;
  }

  public void verify(long tenantId, long userId, FileMetadata metadata) {
    if (tenantId <= 0 || userId <= 0) {
      throw new BusinessException(FileErrors.INVALID_METADATA);
    }
    Objects.requireNonNull(metadata, "metadata must not be null");
    if (metadata.sizeBytes() > maxSingleFileBytes) {
      throw new BusinessException(FileErrors.FILE_SIZE_LIMIT_EXCEEDED);
    }
  }

  public long maxSingleFileBytes() {
    return maxSingleFileBytes;
  }
}
