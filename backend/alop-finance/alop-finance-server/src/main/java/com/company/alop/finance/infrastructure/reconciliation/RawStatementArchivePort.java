package com.company.alop.finance.infrastructure.reconciliation;

import java.time.LocalDate;

/**
 * Port for archiving raw official channel statement files (with SHA-256 integrity hash)
 * into MinIO/S3-compatible object storage.
 */
public interface RawStatementArchivePort {

  record ArchivedStatementFile(
      String bucket,
      String objectKey,
      String sha256Hex,
      long sizeBytes,
      String storageProvider) {}

  ArchivedStatementFile archive(
      long tenantId,
      String channel,
      LocalDate statementDate,
      String rawContent,
      String sha256Hex);
}
