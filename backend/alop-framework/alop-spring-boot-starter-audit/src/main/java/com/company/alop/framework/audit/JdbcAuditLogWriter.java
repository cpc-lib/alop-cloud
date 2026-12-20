package com.company.alop.framework.audit;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.Objects;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Append-only JDBC writer for immutable {@code audit_log} records.
 * Supports transactional insertion using a caller-owned {@link Connection} as well as
 * standalone auto-commit insertion via {@link DataSource}. Never updates or deletes rows.
 */
public final class JdbcAuditLogWriter {

  private static final String INSERT_SQL =
      "INSERT INTO audit_log ("
          + "id, tenant_id, operator_id, support_session_id, business_type, business_id, action, "
          + "before_snapshot, after_snapshot, reason, ip, device, trace_id, created_at"
          + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

  private final LongSupplier idGenerator;

  public JdbcAuditLogWriter(LongSupplier idGenerator) {
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
  }

  public long append(Connection conn, AuditLogEntry entry) throws SQLException {
    Objects.requireNonNull(conn, "conn must not be null");
    Objects.requireNonNull(entry, "entry must not be null");
    long id = idGenerator.getAsLong();
    try (PreparedStatement ps = conn.prepareStatement(INSERT_SQL)) {
      ps.setLong(1, id);
      ps.setLong(2, entry.tenantId());
      setNullableLong(ps, 3, entry.operatorId());
      setNullableLong(ps, 4, entry.supportSessionId());
      ps.setString(5, entry.businessType());
      ps.setLong(6, entry.businessId());
      ps.setString(7, entry.action());
      setNullableString(ps, 8, entry.beforeSnapshotJson());
      setNullableString(ps, 9, entry.afterSnapshotJson());
      setNullableString(ps, 10, entry.reason());
      setNullableString(ps, 11, entry.ip());
      setNullableString(ps, 12, entry.device());
      setNullableString(ps, 13, entry.traceId());
      ps.setTimestamp(14, Timestamp.from(entry.createdAt()));
      ps.executeUpdate();
    }
    return id;
  }

  public long append(DataSource dataSource, AuditLogEntry entry) throws SQLException {
    Objects.requireNonNull(dataSource, "dataSource must not be null");
    try (Connection conn = dataSource.getConnection()) {
      return append(conn, entry);
    }
  }

  private static void setNullableLong(PreparedStatement ps, int index, Long value) throws SQLException {
    if (value == null) {
      ps.setNull(index, Types.BIGINT);
    } else {
      ps.setLong(index, value);
    }
  }

  private static void setNullableString(PreparedStatement ps, int index, String value) throws SQLException {
    if (value == null) {
      ps.setNull(index, Types.VARCHAR);
    } else {
      ps.setString(index, value);
    }
  }
}
