package com.company.alop.file.api.event;

import java.time.Instant;

/** Metadata-only event emitted when a file upload is initiated (never contains file bytes). */
public record FileUploadedEvent(
    String eventId,
    long tenantId,
    long fileId,
    String bucket,
    String objectKey,
    String contentType,
    long sizeBytes,
    String sha256,
    Instant occurredAt) {}
