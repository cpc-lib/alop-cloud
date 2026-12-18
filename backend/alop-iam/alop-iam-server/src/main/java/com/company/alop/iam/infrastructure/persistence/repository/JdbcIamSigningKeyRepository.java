package com.company.alop.iam.infrastructure.persistence.repository;

import com.company.alop.iam.application.service.IamSigningKeyRecord;
import com.company.alop.iam.application.service.IamSigningKeyRepository;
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
import javax.sql.DataSource;

/**
 * Lock-free JDBC repository for DB-encrypted IAM RSA signing keys.
 * Uses optimistic CAS (WHERE kid = ? AND status = ? AND version = ?) for status transitions.
 */
public class JdbcIamSigningKeyRepository implements IamSigningKeyRepository {

  private final DataSource dataSource;

  public JdbcIamSigningKeyRepository(DataSource dataSource) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
  }

  @Override
  public void insert(IamSigningKeyRecord record) throws SQLException {
    String sql = "INSERT INTO iam_signing_key "
        + "(kid, algorithm, public_key_pem, private_key_ciphertext, status, created_at, activated_at, retired_at, version) "
        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setString(1, record.kid());
      ps.setString(2, record.algorithm());
      ps.setString(3, record.publicKeyPem());
      ps.setString(4, record.privateKeyCiphertext());
      ps.setString(5, record.status());
      ps.setTimestamp(6, toTimestamp(record.createdAt() != null ? record.createdAt() : Instant.now()));
      ps.setTimestamp(7, toTimestamp(record.activatedAt()));
      ps.setTimestamp(8, toTimestamp(record.retiredAt()));
      ps.setInt(9, record.version());
      ps.executeUpdate();
    }
  }

  @Override
  public Optional<IamSigningKeyRecord> findLatestActive() throws SQLException {
    String sql = "SELECT kid, algorithm, public_key_pem, private_key_ciphertext, status, "
        + "created_at, activated_at, retired_at, version "
        + "FROM iam_signing_key WHERE status = 'ACTIVE' ORDER BY created_at DESC, kid DESC LIMIT 1";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql);
         ResultSet rs = ps.executeQuery()) {
      return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
    }
  }

  @Override
  public Optional<IamSigningKeyRecord> findByKid(String kid) throws SQLException {
    String sql = "SELECT kid, algorithm, public_key_pem, private_key_ciphertext, status, "
        + "created_at, activated_at, retired_at, version "
        + "FROM iam_signing_key WHERE kid = ?";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setString(1, kid);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
      }
    }
  }

  @Override
  public List<IamSigningKeyRecord> findPublishableKeys() throws SQLException {
    String sql = "SELECT kid, algorithm, public_key_pem, private_key_ciphertext, status, "
        + "created_at, activated_at, retired_at, version "
        + "FROM iam_signing_key WHERE status IN ('ACTIVE', 'VERIFY_ONLY') ORDER BY created_at DESC, kid DESC";
    List<IamSigningKeyRecord> list = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql);
         ResultSet rs = ps.executeQuery()) {
      while (rs.next()) {
        list.add(mapRow(rs));
      }
    }
    return List.copyOf(list);
  }

  @Override
  public boolean compareAndUpdateStatus(String kid, String expectedStatus, int expectedVersion, String newStatus)
      throws SQLException {
    boolean retiring = IamSigningKeyRecord.STATUS_RETIRED.equals(newStatus);
    String sql = retiring
        ? "UPDATE iam_signing_key SET status = ?, retired_at = ?, version = version + 1 "
            + "WHERE kid = ? AND status = ? AND version = ?"
        : "UPDATE iam_signing_key SET status = ?, version = version + 1 "
            + "WHERE kid = ? AND status = ? AND version = ?";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      if (retiring) {
        ps.setString(1, newStatus);
        ps.setTimestamp(2, Timestamp.from(Instant.now()));
        ps.setString(3, kid);
        ps.setString(4, expectedStatus);
        ps.setInt(5, expectedVersion);
      } else {
        ps.setString(1, newStatus);
        ps.setString(2, kid);
        ps.setString(3, expectedStatus);
        ps.setInt(4, expectedVersion);
      }
      return ps.executeUpdate() == 1;
    }
  }

  private static IamSigningKeyRecord mapRow(ResultSet rs) throws SQLException {
    return new IamSigningKeyRecord(
        rs.getString("kid"),
        rs.getString("algorithm"),
        rs.getString("public_key_pem"),
        rs.getString("private_key_ciphertext"),
        rs.getString("status"),
        toInstant(rs.getTimestamp("created_at")),
        toInstant(rs.getTimestamp("activated_at")),
        toInstant(rs.getTimestamp("retired_at")),
        rs.getInt("version")
    );
  }

  private static Timestamp toTimestamp(Instant instant) {
    return instant == null ? null : Timestamp.from(instant);
  }

  private static Instant toInstant(Timestamp ts) {
    return ts == null ? null : ts.toInstant();
  }
}
