package com.company.alop.file.api.dto;

import com.company.alop.file.api.enums.FileStatus;
import com.company.alop.file.api.enums.VirusScanStatus;

/** External metadata transfer object for a tenant-scoped file object (never carries raw bytes). */
public record FileObjectDto(
    long id,
    long tenantId,
    String objectKey,
    String bucket,
    String originalName,
    String contentType,
    long sizeBytes,
    String sha256,
    VirusScanStatus virusScanStatus,
    FileStatus status,
    int version) {}
