package com.company.alop.file.domain.policy;

import com.company.alop.file.domain.fileobject.FileObject;
import com.company.alop.file.domain.model.ObjectKey;
import java.util.Objects;

/**
 * Policy enforcing presigned URL security invariants:
 * bounded TTL (60s..3600s), tenant namespace prefix match, and mandatory virus-scan pass before GET.
 */
public final class PresignedUrlPolicy {

  public static final int MIN_TTL_SECONDS = 60;
  public static final int MAX_TTL_SECONDS = 3600;
  public static final int DEFAULT_UPLOAD_TTL_SECONDS = 900;
  public static final int DEFAULT_DOWNLOAD_TTL_SECONDS = 300;

  private PresignedUrlPolicy() {
  }

  public static int clampTtlSeconds(int requestedSeconds) {
    if (requestedSeconds < MIN_TTL_SECONDS) {
      return MIN_TTL_SECONDS;
    }
    return Math.min(requestedSeconds, MAX_TTL_SECONDS);
  }

  public static int authorizeUpload(long requestingTenantId, ObjectKey objectKey, int requestedTtlSeconds) {
    Objects.requireNonNull(objectKey, "objectKey must not be null");
    objectKey.assertBelongsToTenant(requestingTenantId);
    return clampTtlSeconds(requestedTtlSeconds);
  }

  public static int authorizeDownload(long requestingTenantId, FileObject fileObject, int requestedTtlSeconds) {
    Objects.requireNonNull(fileObject, "fileObject must not be null");
    fileObject.assertTenant(requestingTenantId);
    fileObject.objectKey().assertBelongsToTenant(requestingTenantId);
    fileObject.requireDownloadable();
    return clampTtlSeconds(requestedTtlSeconds);
  }
}
