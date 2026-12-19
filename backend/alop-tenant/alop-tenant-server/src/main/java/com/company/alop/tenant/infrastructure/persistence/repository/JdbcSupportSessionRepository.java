package com.company.alop.tenant.infrastructure.persistence.repository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Lock-free JDBC repository for the frozen {@code alop_tenant.support_session} table.
 * Never uses SELECT ... FOR UPDATE; revocation uses conditional CAS on status='ACTIVE'.
 */
public class JdbcSupportSessionRepository {

  public record SupportSessionRecord(
      long id, long platformUserId, long tenantId, String reason,
      String permissionsJson, Instant startTime, Instant expireTime, String status, Instant createdAt) {}

  private final DataSource dataSource;
  private final LongSupplier idGenerator;

  public JdbcSupportSessionRepository(DataSource dataSource, LongSupplier idGenerator) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
  }

  public SupportSessionRecord create(
      long platformUserId, long tenantId, String reason, String permissionsJson,
      Instant startTime, Instant expireTime) throws SQLException {
    long id = idGenerator.getAsLong();
    String perms = (permissionsJson == null || permissionsJson.isBlank()) ? "[]" : permissionsJson;
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO support_session (id, platform_user_id, tenant_id, reason, permissions_json, "
                 + "start_time, expire_time, status, created_at) "
                 + "VALUES (?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?)")) {
      ps.setLong(1, id);
      ps.setLong(2, platformUserId);
      ps.setLong(3, tenantId);
      ps.setString(4, reason);
      ps.setString(5, perms);
      ps.setTimestamp(6, Timestamp.from(startTime));
      ps.setTimestamp(7, Timestamp.from(expireTime));
      ps.setTimestamp(8, Timestamp.from(startTime));
      ps.executeUpdate();
    }
    return new SupportSessionRecord(
        id, platformUserId, tenantId, reason, perms, startTime, expireTime, "ACTIVE", startTime);
  }

  public Optional<SupportSessionRecord> findById(long id) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, platform_user_id, tenant_id, reason, permissions_json, start_time, "
                 + "expire_time, status, created_at FROM support_session WHERE id = ?")) {
      ps.setLong(1, id);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          return Optional.empty();
        }
        return Optional.of(new SupportSessionRecord(
            rs.getLong("id"), rs.getLong("platform_user_id"), rs.getLong("tenant_id"),
            rs.getString("reason"), rs.getString("permissions_json"),
            rs.getTimestamp("start_time").toInstant(), rs.getTimestamp("expire_time").toInstant(),
            rs.getString("status"), rs.getTimestamp("created_at").toInstant()));
      }
    }
  }

  public boolean revoke(long id) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "UPDATE support_session SET status = 'REVOKED' WHERE id = ? AND status = 'ACTIVE'")) {
      ps.setLong(1, id);
      return ps.executeUpdate() == 1;
    }
  }
}
