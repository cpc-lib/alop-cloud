package com.company.alop.file.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.ErrorDefinition;
import java.time.Instant;

/**
 * Anticorruption port for RustFS/S3 presigned PUT/GET URL generation.
 * Defaults to fail-closed {@link #unconfigured()} returning {@code 501 STORAGE_PROVIDER_NOT_CONFIGURED}.
 */
public interface ObjectStoragePresignPort {

  ErrorDefinition STORAGE_PROVIDER_NOT_CONFIGURED = new ErrorDefinition(
      "STORAGE_PROVIDER_NOT_CONFIGURED",
      501,
      false,
      "Object storage provider (RustFS/S3) is not configured");

  record PresignedUrl(String method, String url, Instant expiresAt) {
  }

  PresignedUrl presignPut(String bucket, String objectKey, String contentType, int expiresSeconds);

  PresignedUrl presignGet(String bucket, String objectKey, int expiresSeconds);

  static ObjectStoragePresignPort unconfigured() {
    return new ObjectStoragePresignPort() {
      @Override
      public PresignedUrl presignPut(String bucket, String objectKey, String contentType, int expiresSeconds) {
        throw new BusinessException(STORAGE_PROVIDER_NOT_CONFIGURED);
      }

      @Override
      public PresignedUrl presignGet(String bucket, String objectKey, int expiresSeconds) {
        throw new BusinessException(STORAGE_PROVIDER_NOT_CONFIGURED);
      }
    };
  }
}
