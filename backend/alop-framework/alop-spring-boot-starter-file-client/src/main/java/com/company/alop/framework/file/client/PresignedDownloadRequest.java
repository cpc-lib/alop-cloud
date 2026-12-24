package com.company.alop.framework.file.client;

import java.time.Duration;

/**
 * Request to generate a short-lived presigned download URL for a tenant-owned object.
 */
public record PresignedDownloadRequest(
        long tenantId,
        String bucket,
        String objectKey,
        Duration expiresIn,
        String responseContentDisposition
) {

    public static final Duration MAX_EXPIRES_IN = Duration.ofHours(24);

    public PresignedDownloadRequest {
        if (tenantId <= 0) {
            throw new IllegalArgumentException("tenantId must be positive");
        }
        if (bucket == null || bucket.isBlank()) {
            throw new IllegalArgumentException("bucket must not be blank");
        }
        if (objectKey == null || objectKey.isBlank()) {
            throw new IllegalArgumentException("objectKey must not be blank");
        }
        if (expiresIn == null || expiresIn.isZero() || expiresIn.isNegative()) {
            throw new IllegalArgumentException("expiresIn must be positive");
        }
        if (expiresIn.compareTo(MAX_EXPIRES_IN) > 0) {
            throw new IllegalArgumentException("expiresIn must not exceed " + MAX_EXPIRES_IN);
        }
        bucket = bucket.trim();
        objectKey = objectKey.trim();
        responseContentDisposition = responseContentDisposition == null ? "" : responseContentDisposition.trim();
    }

    public static PresignedDownloadRequest of(long tenantId, String bucket, String objectKey, Duration expiresIn) {
        return new PresignedDownloadRequest(tenantId, bucket, objectKey, expiresIn, "");
    }
}
