package com.company.alop.iam.infrastructure.persistence.repository;

import com.company.alop.iam.application.service.ExternalIdentityBindingResolver;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Persistent JDBC binding store for {@code user_external_identity} ({@code provider, app_id, open_id -> user_id}).
 * Strictly matches active bindings by {@code (provider, app_id, open_id)} to prevent cross-app collisions.
 * Never uses pessimistic locks; rebind/unbind use optimistic CAS on {@code version}.
 */
public class JdbcExternalIdentityBindingResolver implements ExternalIdentityBindingResolver {

  private final DataSource dataSource;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public JdbcExternalIdentityBindingResolver(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @Override
  public Optional<Long> findBoundUserId(String provider, String appId, String openId, String unionId) {
    if (isBlank(provider) || isBlank(appId) || isBlank(openId)) {
      return Optional.empty();
    }
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT user_id FROM user_external_identity "
                 + "WHERE provider = ? AND app_id = ? AND open_id = ? AND status = 'ACTIVE'")) {
      ps.setString(1, provider.trim().toUpperCase());
      ps.setString(2, appId.trim());
      ps.setString(3, openId.trim());
      try (ResultSet rs = ps.executeQuery()) {
        if (rs.next()) {
          long uid = rs.getLong(1);
          return uid > 0 ? Optional.of(uid) : Optional.empty();
        }
        return Optional.empty();
      }
    } catch (SQLException ex) {
      return Optional.empty();
    }
  }

  public long bindIdentity(String provider, String appId, String openId, String unionId, long userId)
      throws SQLException {
    if (isBlank(provider) || isBlank(appId) || isBlank(openId) || userId <= 0) {
      throw new IllegalArgumentException("provider, appId, openId, and positive userId are required");
    }
    long id = idGenerator.getAsLong();
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO user_external_identity "
                 + "(id, provider, app_id, open_id, union_id, user_id, status, version, created_at, updated_at) "
                 + "VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE', 0, ?, ?)")) {
      ps.setLong(1, id);
      ps.setString(2, provider.trim().toUpperCase());
      ps.setString(3, appId.trim());
      ps.setString(4, openId.trim());
      ps.setString(5, isBlank(unionId) ? null : unionId.trim());
      ps.setLong(6, userId);
      ps.setTimestamp(7, Timestamp.from(now));
      ps.setTimestamp(8, Timestamp.from(now));
      ps.executeUpdate();
    }
    return id;
  }

  public boolean revokeBinding(String provider, String appId, String openId, long userId, int expectedVersion)
      throws SQLException {
    if (isBlank(provider) || isBlank(appId) || isBlank(openId) || userId <= 0) {
      return false;
    }
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "UPDATE user_external_identity SET status = 'REVOKED', version = version + 1, updated_at = ? "
                 + "WHERE provider = ? AND app_id = ? AND open_id = ? AND user_id = ? "
                 + "AND status = 'ACTIVE' AND version = ?")) {
      ps.setTimestamp(1, Timestamp.from(clock.instant()));
      ps.setString(2, provider.trim().toUpperCase());
      ps.setString(3, appId.trim());
      ps.setString(4, openId.trim());
      ps.setLong(5, userId);
      ps.setInt(6, expectedVersion);
      return ps.executeUpdate() == 1;
    }
  }

  private static boolean isBlank(String val) {
    return val == null || val.isBlank();
  }
}
