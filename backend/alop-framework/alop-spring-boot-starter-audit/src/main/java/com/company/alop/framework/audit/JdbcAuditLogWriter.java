package com.company.alop.framework.audit;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Objects;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Append-only MyBatis-Plus + XML writer for immutable {@code audit_log} records.
 * Supports transactional insertion using a caller-owned {@link Connection} as well as
 * standalone auto-commit insertion via {@link DataSource}. Never updates or deletes rows.
 */
public final class JdbcAuditLogWriter {

  private final LongSupplier idGenerator;

  public JdbcAuditLogWriter(LongSupplier idGenerator) {
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
  }

  public long append(Connection conn, AuditLogEntry entry) throws SQLException {
    Objects.requireNonNull(conn, "conn must not be null");
    Objects.requireNonNull(entry, "entry must not be null");
    long id = idGenerator.getAsLong();
    AuditMapperSupport.onConnection(conn, mapper -> {
      mapper.insertAuditLog(
          id,
          entry.tenantId(),
          entry.operatorId(),
          entry.supportSessionId(),
          entry.businessType(),
          entry.businessId(),
          entry.action(),
          entry.beforeSnapshotJson(),
          entry.afterSnapshotJson(),
          entry.reason(),
          entry.ip(),
          entry.device(),
          entry.traceId(),
          Timestamp.from(entry.createdAt()));
      return null;
    });
    return id;
  }

  public long append(DataSource dataSource, AuditLogEntry entry) throws SQLException {
    Objects.requireNonNull(dataSource, "dataSource must not be null");
    try (Connection conn = dataSource.getConnection()) {
      return append(conn, entry);
    }
  }
}
