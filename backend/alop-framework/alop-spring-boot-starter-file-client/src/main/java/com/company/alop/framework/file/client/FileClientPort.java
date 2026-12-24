package com.company.alop.framework.file.client;

import java.net.URI;
import java.util.Optional;

/**
 * Metadata and presigned URL port for tenant-isolated file access.
 * Implementations must never carry raw file bytes over asynchronous message queues.
 */
public interface FileClientPort {

    /**
     * Registers or updates object metadata for a tenant-owned file.
     */
    FileObjectReference registerMetadata(FileObjectReference reference);

    /**
     * Creates a bounded, short-lived presigned download URL for a tenant-owned file.
     */
    URI createPresignedDownloadUrl(PresignedDownloadRequest request);

    /**
     * Looks up metadata for a tenant-owned file by object key.
     */
    Optional<FileObjectReference> findMetadata(long tenantId, String objectKey);

    /**
     * Deletes a tenant-owned object reference. Returns {@code true} if deleted.
     */
    boolean deleteObject(long tenantId, String objectKey);
}
