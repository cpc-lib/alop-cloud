package com.company.alop.file.domain.metadata;

import com.company.alop.file.domain.model.FileErrors;
import com.company.alop.file.domain.model.ObjectKey;
import com.company.alop.framework.common.error.BusinessException;

/** Immutable validated metadata describing a file object (never stores raw bytes). */
public record FileMetadata(
    String bucket,
    String originalName,
    String contentType,
    long sizeBytes,
    String sha256) {

  public static final String DEFAULT_BUCKET = "alop-default";
  public static final String DEFAULT_CONTENT_TYPE = "application/octet-stream";

  public FileMetadata {
    if (originalName == null || originalName.isBlank() || sizeBytes <= 0) {
      throw new BusinessException(FileErrors.INVALID_METADATA);
    }
    bucket = (bucket == null || bucket.isBlank()) ? DEFAULT_BUCKET : bucket.trim();
    if (bucket.contains("/") || bucket.contains("\\") || bucket.contains("..")) {
      throw new BusinessException(FileErrors.INVALID_METADATA);
    }
    originalName = originalName.trim();
    contentType = (contentType == null || contentType.isBlank()) ? DEFAULT_CONTENT_TYPE : contentType.trim();
    sha256 = (sha256 == null) ? "" : sha256.trim();
  }

  public String sanitizedName() {
    return ObjectKey.sanitizeFilename(originalName);
  }
}
