package com.company.alop.iam.infrastructure.persistence.repository;

import com.company.alop.iam.application.service.AuthRepository;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;

/**
 * Lock-free JDBC repository for IAM authentication, memberships, roles, and effective permissions.
 */
public class JdbcAuthRepository implements AuthRepository {

  private final DataSource dataSource;

  public JdbcAuthRepository(DataSource dataSource) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
  }

  @Override
  public Optional<UserRecord> findUserByUsername(String username) throws SQLException {
    String sql = "SELECT id, username, password_hash, status FROM platform_user WHERE username = ?";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setString(1, username);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? Optional.of(mapUser(rs)) : Optional.empty();
      }
    }
  }

  @Override
  public Optional<UserRecord> findUserById(long userId) throws SQLException {
    String sql = "SELECT id, username, password_hash, status FROM platform_user WHERE id = ?";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, userId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? Optional.of(mapUser(rs)) : Optional.empty();
      }
    }
  }

  @Override
  public List<MembershipRecord> findActiveMembershipsByUserId(long userId) throws SQLException {
    String sql = "SELECT id, tenant_id, user_id, display_name, status "
        + "FROM tenant_user_membership WHERE user_id = ? AND status = 'ACTIVE' ORDER BY id ASC";
    List<MembershipRecord> list = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, userId);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          list.add(new MembershipRecord(
              rs.getLong("id"),
              rs.getLong("tenant_id"),
              rs.getLong("user_id"),
              rs.getString("display_name"),
              rs.getString("status")
          ));
        }
      }
    }
    return List.copyOf(list);
  }

  @Override
  public List<RoleSummary> findActiveRolesByMembership(long tenantId, long membershipId) throws SQLException {
    String sql = "SELECT r.id, r.role_code, r.role_name, r.status "
        + "FROM user_role ur "
        + "INNER JOIN role r ON r.id = ur.role_id AND r.tenant_id = ur.tenant_id "
        + "WHERE ur.tenant_id = ? AND ur.membership_id = ? AND r.status = 'ACTIVE' "
        + "ORDER BY r.id ASC";
    List<RoleSummary> list = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, tenantId);
      ps.setLong(2, membershipId);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          list.add(new RoleSummary(
              rs.getLong("id"),
              rs.getString("role_code"),
              rs.getString("role_name"),
              rs.getString("status")
          ));
        }
      }
    }
    return List.copyOf(list);
  }

  @Override
  public List<String> findEffectivePermissions(long tenantId, long membershipId) throws SQLException {
    String sql = "SELECT DISTINCT p.permission_code "
        + "FROM user_role ur "
        + "INNER JOIN role r ON r.id = ur.role_id AND r.tenant_id = ur.tenant_id AND r.status = 'ACTIVE' "
        + "INNER JOIN role_permission rp ON rp.role_id = r.id "
        + "INNER JOIN permission p ON p.id = rp.permission_id "
        + "WHERE ur.tenant_id = ? AND ur.membership_id = ? "
        + "ORDER BY p.permission_code ASC";
    List<String> list = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, tenantId);
      ps.setLong(2, membershipId);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          list.add(rs.getString("permission_code"));
        }
      }
    }
    return List.copyOf(list);
  }

  private static UserRecord mapUser(ResultSet rs) throws SQLException {
    return new UserRecord(
        rs.getLong("id"),
        rs.getString("username"),
        rs.getString("password_hash"),
        rs.getString("status")
    );
  }
}
