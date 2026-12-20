package com.company.alop.framework.audit;

import java.io.IOException;

/**
 * Append-only archive sink for cold immutable {@code audit_log} batches produced by
 * {@link JdbcAuditLogArchiveExporter}.
 */
public interface AuditArchiveSink {

  record StoredArchive(String dataObjectKey, String manifestObjectKey, String retentionUntilIso) {
  }

  StoredArchive store(
      String keyPrefix,
      byte[] jsonlPayload,
      JdbcAuditLogArchiveExporter.ArchiveManifest manifest) throws IOException;
}
