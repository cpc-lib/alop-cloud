package com.company.alop.file.api.event;

import com.company.alop.file.api.enums.FileStatus;
import com.company.alop.file.api.enums.VirusScanStatus;
import java.time.Instant;

/** Metadata-only event emitted when a virus scan finishes for a file object. */
public record FileScanCompletedEvent(
    String eventId,
    long tenantId,
    long fileId,
    VirusScanStatus scanStatus,
    FileStatus fileStatus,
    String detail,
    int version,
    Instant occurredAt) {}
