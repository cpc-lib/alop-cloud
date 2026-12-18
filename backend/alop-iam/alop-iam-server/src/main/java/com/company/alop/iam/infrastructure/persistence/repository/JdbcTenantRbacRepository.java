package com.company.alop.iam.infrastructure.persistence.repository;

import com.company.alop.iam.application.service.TenantRbacRepository;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;

/**
 * Lock-free, tenant-scoped JDBC repository for IAM RBAC (users, roles, permissions, memberships).
 * Never uses SELECT ... FOR UPDATE; membership status transitions use optimistic CAS when version is supplied.
 */
public class JdbcTenantRbacRepository implements TenantRbacRepository {

  private final DataSource dataSource;

  public JdbcTenantRbacRepository(DataSource dataSource) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
  }

  @Override
  public List<TenantUserView> listUsers(long tenantId, String keyword, String status, int offset, int limit)
      throws SQLException {
    StringBuilder sql = new StringBuilder(
        "SELECT u.id AS user_id, m.id AS membership_id, u.username, m.display_name, m.status, m.primary_org_id, m.version "
            + "FROM tenant_user_membership m "
            + "INNER JOIN platform_user u ON u.id = m.user_id "
            + "WHERE m.tenant_id = ? ");
    List<Object> params = new ArrayList<>();
    params.add(tenantId);
    if (status != null && !status.isBlank()) {
      sql.append("AND m.status = ? ");
      params.add(status.trim());
    }
    if (keyword != null && !keyword.isBlank()) {
      sql.append("AND (u.username LIKE ? OR m.display_name LIKE ?) ");
      String pattern = "%" + keyword.trim() + "%";
      params.add(pattern);
      params.add(pattern);
    }
    sql.append("ORDER BY m.id ASC LIMIT ? OFFSET ?");
    params.add(limit);
    params.add(offset);

    List<TenantUserView> list = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql.toString())) {
      for (int i = 0; i < params.size(); i++) {
        ps.setObject(i + 1, params.get(i));
      }
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          list.add(mapUserView(rs));
        }
      }
    }
    return List.copyOf(list);
  }

  @Override
  public Optional<TenantUserView> findUserInTenant(long tenantId, long userId) throws SQLException {
    String sql = "SELECT u.id AS user_id, m.id AS membership_id, u.username, m.display_name, m.status, m.primary_org_id, m.version "
        + "FROM tenant_user_membership m "
        + "INNER JOIN platform_user u ON u.id = m.user_id "
        + "WHERE m.tenant_id = ? AND m.user_id = ?";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, tenantId);
      ps.setLong(2, userId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? Optional.of(mapUserView(rs)) : Optional.empty();
      }
    }
  }

  @Override
  public long createUserWithMembership(
      long userId, long membershipId, long tenantId, String username,
      String passwordHash, String displayName, Long primaryOrgId, List<Long> roleIds) throws SQLException {
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      try {
        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO platform_user (id, username, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')")) {
          ps.setLong(1, userId);
          ps.setString(2, username);
          ps.setString(3, passwordHash);
          ps.executeUpdate();
        }
        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO tenant_user_membership (id, tenant_id, user_id, display_name, primary_org_id, status, version) "
                + "VALUES (?, ?, ?, ?, ?, 'ACTIVE', 0)")) {
          ps.setLong(1, membershipId);
          ps.setLong(2, tenantId);
          ps.setLong(3, userId);
          ps.setString(4, displayName);
          if (primaryOrgId == null) {
            ps.setNull(5, Types.BIGINT);
          } else {
            ps.setLong(5, primaryOrgId);
          }
          ps.executeUpdate();
        }
        replaceUserRoles(conn, tenantId, membershipId, roleIds);
        conn.commit();
        committed = true;
        return userId;
      } catch (SQLException | RuntimeException | Error ex) {
        rollbackQuietly(conn);
        throw ex;
      } finally {
        if (committed) {
          conn.setAutoCommit(prev);
        }
      }
    }
  }

  @Override
  public boolean updateUserMembership(
      long tenantId, long userId, String displayName, String status,
      List<Long> roleIds, Integer expectedVersion) throws SQLException {
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      try {
        Long membershipId = findMembershipId(conn, tenantId, userId);
        if (membershipId == null) {
          conn.rollback();
          return false;
        }
        String sql = expectedVersion != null
            ? "UPDATE tenant_user_membership SET display_name = COALESCE(?, display_name), "
                + "status = COALESCE(?, status), version = version + 1 "
                + "WHERE id = ? AND tenant_id = ? AND version = ?"
            : "UPDATE tenant_user_membership SET display_name = COALESCE(?, display_name), "
                + "status = COALESCE(?, status), version = version + 1 "
                + "WHERE id = ? AND tenant_id = ?";
        int updated;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
          ps.setString(1, displayName);
          ps.setString(2, status);
          ps.setLong(3, membershipId);
          ps.setLong(4, tenantId);
          if (expectedVersion != null) {
            ps.setInt(5, expectedVersion);
          }
          updated = ps.executeUpdate();
        }
        if (updated != 1) {
          conn.rollback();
          return false;
        }
        if (roleIds != null) {
          replaceUserRoles(conn, tenantId, membershipId, roleIds);
        }
        conn.commit();
        committed = true;
        return true;
      } catch (SQLException | RuntimeException | Error ex) {
        rollbackQuietly(conn);
        throw ex;
      } finally {
        if (committed) {
          conn.setAutoCommit(prev);
        }
      }
    }
  }

  @Override
  public boolean disableUserMembership(long tenantId, long userId, Integer expectedVersion) throws SQLException {
    String sql = expectedVersion != null
        ? "UPDATE tenant_user_membership SET status = 'DISABLED', version = version + 1 "
            + "WHERE tenant_id = ? AND user_id = ? AND status = 'ACTIVE' AND version = ?"
        : "UPDATE tenant_user_membership SET status = 'DISABLED', version = version + 1 "
            + "WHERE tenant_id = ? AND user_id = ? AND status = 'ACTIVE'";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, tenantId);
      ps.setLong(2, userId);
      if (expectedVersion != null) {
        ps.setInt(3, expectedVersion);
      }
      return ps.executeUpdate() == 1;
    }
  }

  @Override
  public List<RoleRecord> listRoles(long tenantId) throws SQLException {
    String sql = "SELECT id, tenant_id, role_code, role_name, status, risk_level "
        + "FROM role WHERE tenant_id = ? ORDER BY id ASC";
    List<RoleRecord> list = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, tenantId);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          list.add(new RoleRecord(
              rs.getLong("id"), rs.getLong("tenant_id"),
              rs.getString("role_code"), rs.getString("role_name"),
              rs.getString("status"), rs.getInt("risk_level")));
        }
      }
    }
    return List.copyOf(list);
  }

  @Override
  public long createRole(long roleId, long tenantId, String roleCode, String roleName, List<Long> permissionIds)
      throws SQLException {
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      try {
        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO role (id, tenant_id, role_code, role_name, status, risk_level) "
                + "VALUES (?, ?, ?, ?, 'ACTIVE', 1)")) {
          ps.setLong(1, roleId);
          ps.setLong(2, tenantId);
          ps.setString(3, roleCode);
          ps.setString(4, roleName);
          ps.executeUpdate();
        }
        replaceRolePermissions(conn, roleId, permissionIds);
        conn.commit();
        committed = true;
        return roleId;
      } catch (SQLException | RuntimeException | Error ex) {
        rollbackQuietly(conn);
        throw ex;
      } finally {
        if (committed) {
          conn.setAutoCommit(prev);
        }
      }
    }
  }

  @Override
  public boolean updateRole(long tenantId, long roleId, String roleName, String status, List<Long> permissionIds)
      throws SQLException {
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      try {
        int updated;
        try (PreparedStatement ps = conn.prepareStatement(
            "UPDATE role SET role_name = COALESCE(?, role_name), status = COALESCE(?, status) "
                + "WHERE id = ? AND tenant_id = ?")) {
          ps.setString(1, roleName);
          ps.setString(2, status);
          ps.setLong(3, roleId);
          ps.setLong(4, tenantId);
          updated = ps.executeUpdate();
        }
        if (updated != 1) {
          conn.rollback();
          return false;
        }
        if (permissionIds != null) {
          replaceRolePermissions(conn, roleId, permissionIds);
        }
        conn.commit();
        committed = true;
        return true;
      } catch (SQLException | RuntimeException | Error ex) {
        rollbackQuietly(conn);
        throw ex;
      } finally {
        if (committed) {
          conn.setAutoCommit(prev);
        }
      }
    }
  }

  @Override
  public List<PermissionRecord> listAllPermissions() throws SQLException {
    String sql = "SELECT id, permission_code, permission_name, module_code FROM permission ORDER BY module_code ASC, id ASC";
    List<PermissionRecord> list = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql);
         ResultSet rs = ps.executeQuery()) {
      while (rs.next()) {
        list.add(new PermissionRecord(
            rs.getLong("id"), rs.getString("permission_code"),
            rs.getString("permission_name"), rs.getString("module_code")));
      }
    }
    return List.copyOf(list);
  }

  @Override
  public long addTenantMembership(long membershipId, long tenantId, long userId, Long primaryOrgId, List<Long> roleIds)
      throws SQLException {
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      try {
        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO tenant_user_membership (id, tenant_id, user_id, primary_org_id, status, version) "
                + "VALUES (?, ?, ?, ?, 'ACTIVE', 0)")) {
          ps.setLong(1, membershipId);
          ps.setLong(2, tenantId);
          ps.setLong(3, userId);
          if (primaryOrgId == null) {
            ps.setNull(4, Types.BIGINT);
          } else {
            ps.setLong(4, primaryOrgId);
          }
          ps.executeUpdate();
        }
        replaceUserRoles(conn, tenantId, membershipId, roleIds);
        conn.commit();
        committed = true;
        return membershipId;
      } catch (SQLException | RuntimeException | Error ex) {
        rollbackQuietly(conn);
        throw ex;
      } finally {
        if (committed) {
          conn.setAutoCommit(prev);
        }
      }
    }
  }

  @Override
  public boolean removeTenantMembership(long tenantId, long membershipId, Integer expectedVersion) throws SQLException {
    String sql = expectedVersion != null
        ? "UPDATE tenant_user_membership SET status = 'DISABLED', version = version + 1 "
            + "WHERE tenant_id = ? AND id = ? AND status = 'ACTIVE' AND version = ?"
        : "UPDATE tenant_user_membership SET status = 'DISABLED', version = version + 1 "
            + "WHERE tenant_id = ? AND id = ? AND status = 'ACTIVE'";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, tenantId);
      ps.setLong(2, membershipId);
      if (expectedVersion != null) {
        ps.setInt(3, expectedVersion);
      }
      return ps.executeUpdate() == 1;
    }
  }

  private static Long findMembershipId(Connection conn, long tenantId, long userId) throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement(
        "SELECT id FROM tenant_user_membership WHERE tenant_id = ? AND user_id = ?")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, userId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? rs.getLong("id") : null;
      }
    }
  }

  private static void replaceUserRoles(Connection conn, long tenantId, long membershipId, List<Long> roleIds)
      throws SQLException {
    try (PreparedStatement del = conn.prepareStatement(
        "DELETE FROM user_role WHERE tenant_id = ? AND membership_id = ?")) {
      del.setLong(1, tenantId);
      del.setLong(2, membershipId);
      del.executeUpdate();
    }
    if (roleIds == null || roleIds.isEmpty()) {
      return;
    }
    try (PreparedStatement ins = conn.prepareStatement(
        "INSERT INTO user_role (tenant_id, membership_id, role_id) VALUES (?, ?, ?)")) {
      for (Long roleId : roleIds) {
        if (roleId != null && roleId > 0) {
          ins.setLong(1, tenantId);
          ins.setLong(2, membershipId);
          ins.setLong(3, roleId);
          ins.addBatch();
        }
      }
      ins.executeBatch();
    }
  }

  private static void replaceRolePermissions(Connection conn, long roleId, List<Long> permissionIds)
      throws SQLException {
    try (PreparedStatement del = conn.prepareStatement("DELETE FROM role_permission WHERE role_id = ?")) {
      del.setLong(1, roleId);
      del.executeUpdate();
    }
    if (permissionIds == null || permissionIds.isEmpty()) {
      return;
    }
    try (PreparedStatement ins = conn.prepareStatement(
        "INSERT INTO role_permission (role_id, permission_id) VALUES (?, ?)")) {
      for (Long permId : permissionIds) {
        if (permId != null && permId > 0) {
          ins.setLong(1, roleId);
          ins.setLong(2, permId);
          ins.addBatch();
        }
      }
      ins.executeBatch();
    }
  }

  private static TenantUserView mapUserView(ResultSet rs) throws SQLException {
    long orgRaw = rs.getLong("primary_org_id");
    Long primaryOrgId = rs.wasNull() ? null : orgRaw;
    return new TenantUserView(
        rs.getLong("user_id"),
        rs.getLong("membership_id"),
        rs.getString("username"),
        rs.getString("display_name"),
        rs.getString("status"),
        primaryOrgId,
        rs.getInt("version")
    );
  }

  private static void rollbackQuietly(Connection conn) {
    try {
      conn.rollback();
    } catch (SQLException ignored) {
    }
  }
}
