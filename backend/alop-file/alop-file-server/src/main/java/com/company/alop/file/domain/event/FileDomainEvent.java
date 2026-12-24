package com.company.alop.file.domain.event;

import com.company.alop.file.api.enums.FileStatus;
import com.company.alop.file.api.enums.VirusScanStatus;
import java.time.Instant;

/** Metadata-only domain events produced by the file bounded context (never carry file bytes). */
public sealed interface FileDomainEvent
    permits FileDomainEvent.FileMetadataRecorded,
            FileDomainEvent.FileScanTransitioned,
            FileDomainEvent.FileEntityBound {

  long tenantId();

  long fileId();

  Instant occurredAt();

  record FileMetadataRecorded(
      long tenantId,
      long fileId,
      String bucket,
      String objectKey,
      String contentType,
      long sizeBytes,
      String sha256,
      Instant occurredAt) implements FileDomainEvent {}

  record FileScanTransitioned(
      long tenantId,
      long fileId,
      VirusScanStatus scanStatus,
      FileStatus fileStatus,
      String detail,
      int version,
      Instant occurredAt) implements FileDomainEvent {}

  record FileEntityBound(
      long tenantId,
      long fileId,
      long bindingId,
      String businessType,
      long businessId,
      String tag,
      long boundBy,
      Instant occurredAt) implements FileDomainEvent {}
}
