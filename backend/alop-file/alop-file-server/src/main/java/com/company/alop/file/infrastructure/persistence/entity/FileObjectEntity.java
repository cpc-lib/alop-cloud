package com.company.alop.file.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Persistence entity mapping to {@code file_object}. */
public record FileObjectEntity(
    long id,
    long tenantId,
    String objectKey,
    String bucket,
    String originalName,
    String contentType,
    long sizeBytes,
    String sha256,
    String virusScanStatus,
    String status,
    long uploadedBy,
    int version,
    LocalDateTime createdAt,
    LocalDateTime updatedAt) {}
