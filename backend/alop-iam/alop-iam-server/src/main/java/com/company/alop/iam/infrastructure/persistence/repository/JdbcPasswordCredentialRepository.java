package com.company.alop.iam.infrastructure.persistence.repository;

import com.company.alop.framework.audit.AuditLogEntry;
import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.iam.application.service.PasswordCredentialRepository;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Lock-free JDBC credential repository. Serializes concurrent rotations purely through the
 * conditional CAS {@code UPDATE platform_user ... WHERE password_hash = ?} (never row locks via
 * explicit locking reads).
 */
public final class JdbcPasswordCredentialRepository implements PasswordCredentialRepository {

  private final DataSource dataSource;
  private final LongSupplier idGenerator;
  private final JdbcAuditLogWriter auditLogWriter;

  public JdbcPasswordCredentialRepository(
      DataSource dataSource, LongSupplier idGenerator, JdbcAuditLogWriter auditLogWriter) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.auditLogWriter = auditLogWriter;
  }

  @Override
  public Optional<CredentialState> findState(long userId) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT password_changed_at, must_change FROM user_credential_state WHERE user_id = ?")) {
      ps.setLong(1, userId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          return Optional.empty();
        }
        return Optional.of(new CredentialState(
            rs.getTimestamp("password_changed_at").toInstant(), rs.getInt("must_change") == 1));
      }
    }
  }

  @Override
  public Optional<Instant> findUserCreatedAt(long userId) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement("SELECT created_at FROM platform_user WHERE id = ?")) {
      ps.setLong(1, userId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          return Optional.empty();
        }
        Timestamp ts = rs.getTimestamp("created_at");
        return ts == null ? Optional.empty() : Optional.of(ts.toInstant());
      }
    }
  }

  @Override
  public List<String> findRecentHistoryHashes(long userId, int limit) throws SQLException {
    int bounded = Math.max(1, Math.min(limit, 24));
    List<String> out = new ArrayList<>(bounded);
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT password_hash FROM user_password_history WHERE user_id = ? "
                 + "ORDER BY created_at DESC, id DESC LIMIT ?")) {
      ps.setLong(1, userId);
      ps.setInt(2, bounded);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          out.add(rs.getString(1));
        }
      }
    }
    return out;
  }

  @Override
  public boolean rotatePassword(
      long userId, String expectedOldHash, String newHash, Instant now, AuditLogEntry audit) throws SQLException {
    Objects.requireNonNull(expectedOldHash, "expectedOldHash must not be null");
    Objects.requireNonNull(newHash, "newHash must not be null");
    Objects.requireNonNull(now, "now must not be null");
    Timestamp ts = Timestamp.from(now);
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        try (PreparedStatement upd = conn.prepareStatement(
            "UPDATE platform_user SET password_hash = ? WHERE id = ? AND password_hash = ? AND status = 'ACTIVE'")) {
          upd.setString(1, newHash);
          upd.setLong(2, userId);
          upd.setString(3, expectedOldHash);
          if (upd.executeUpdate() != 1) {
            conn.rollback();
            rolledBack = true;
            return false;
          }
        }
        try (PreparedStatement hist = conn.prepareStatement(
            "INSERT INTO user_password_history (id, user_id, password_hash, created_at) VALUES (?, ?, ?, ?)")) {
          hist.setLong(1, idGenerator.getAsLong());
          hist.setLong(2, userId);
          hist.setString(3, expectedOldHash);
          hist.setTimestamp(4, ts);
          hist.executeUpdate();
        }
        int stateUpdated;
        try (PreparedStatement st = conn.prepareStatement(
            "UPDATE user_credential_state SET password_changed_at = ?, must_change = 0, "
                + "version = version + 1, updated_at = ? WHERE user_id = ?")) {
          st.setTimestamp(1, ts);
          st.setTimestamp(2, ts);
          st.setLong(3, userId);
          stateUpdated = st.executeUpdate();
        }
        if (stateUpdated == 0) {
          try (PreparedStatement ins = conn.prepareStatement(
              "INSERT INTO user_credential_state (user_id, password_changed_at, must_change, version, updated_at) "
                  + "VALUES (?, ?, 0, 0, ?)")) {
            ins.setLong(1, userId);
            ins.setTimestamp(2, ts);
            ins.setTimestamp(3, ts);
            ins.executeUpdate();
          }
        }
        if (audit != null && auditLogWriter != null) {
          auditLogWriter.append(conn, audit);
        }
        conn.commit();
        committed = true;
        return true;
      } catch (SQLException | RuntimeException | Error ex) {
        if (!rolledBack) {
          try {
            conn.rollback();
            rolledBack = true;
          } catch (SQLException rbEx) {
            ex.addSuppressed(rbEx);
          }
        }
        throw ex;
      } finally {
        if (committed || rolledBack) {
          try {
            conn.setAutoCommit(prev);
          } catch (SQLException ignored) {
            // connection is returned to the pool regardless
          }
        }
      }
    }
  }
}
