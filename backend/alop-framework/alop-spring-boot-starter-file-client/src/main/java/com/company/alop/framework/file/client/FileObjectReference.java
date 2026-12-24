package com.company.alop.framework.file.client;

import java.util.Objects;

/**
 * Metadata-only reference to a tenant-scoped object stored in object storage.
 * Raw file bytes must never be placed on MQ messages; pass this reference instead.
 */
public record FileObjectReference(
        long tenantId,
        String bucket,
        String objectKey,
        String fileName,
        String contentType,
        long sizeBytes,
        String sha256Checksum,
        String visibility
) {

    public FileObjectReference {
        if (tenantId <= 0) {
            throw new IllegalArgumentException("tenantId must be positive");
        }
        bucket = requireNonBlank(bucket, "bucket");
        objectKey = requireNonBlank(objectKey, "objectKey");
        fileName = requireNonBlank(fileName, "fileName");
        contentType = requireNonBlank(contentType, "contentType");
        if (sizeBytes < 0) {
            throw new IllegalArgumentException("sizeBytes must not be negative");
        }
        sha256Checksum = Objects.requireNonNullElse(sha256Checksum, "").trim();
        visibility = requireNonBlank(visibility, "visibility");
    }

    public String canonicalPath() {
        return "tenant-" + tenantId + "/" + bucket + "/" + objectKey;
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.trim();
    }
}
