package com.company.alop.organization.infrastructure.persistence.repository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;

/**
 * Lock-free, tenant-scoped JDBC repository for organization_unit, management_team,
 * management_team_member, team_resource_relation, resource_acl, and ownership_history.
 */
public class JdbcOrganizationRepository {

  private final DataSource dataSource;

  public JdbcOrganizationRepository(DataSource dataSource) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
  }

  public record OrgUnit(
      long id, long tenantId, Long parentId, String orgCode, String orgName,
      String orgType, String path, int levelNo, String status) {
  }

  public void insertOrgUnit(OrgUnit unit) throws SQLException {
    String sql = "INSERT INTO organization_unit "
        + "(id, tenant_id, parent_id, org_code, org_name, org_type, path, level_no, status) "
        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, unit.id());
      ps.setLong(2, unit.tenantId());
      if (unit.parentId() == null) {
        ps.setNull(3, Types.BIGINT);
      } else {
        ps.setLong(3, unit.parentId());
      }
      ps.setString(4, unit.orgCode());
      ps.setString(5, unit.orgName());
      ps.setString(6, unit.orgType());
      ps.setString(7, unit.path());
      ps.setInt(8, unit.levelNo());
      ps.setString(9, unit.status());
      ps.executeUpdate();
    }
  }

  public Optional<OrgUnit> findOrgUnit(long tenantId, long orgId) throws SQLException {
    String sql = "SELECT id, tenant_id, parent_id, org_code, org_name, org_type, path, level_no, status "
        + "FROM organization_unit WHERE tenant_id = ? AND id = ?";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, tenantId);
      ps.setLong(2, orgId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? Optional.of(mapOrg(rs)) : Optional.empty();
      }
    }
  }

  public List<OrgUnit> listOrgUnits(long tenantId) throws SQLException {
    String sql = "SELECT id, tenant_id, parent_id, org_code, org_name, org_type, path, level_no, status "
        + "FROM organization_unit WHERE tenant_id = ? ORDER BY level_no ASC, id ASC";
    List<OrgUnit> list = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, tenantId);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          list.add(mapOrg(rs));
        }
      }
    }
    return List.copyOf(list);
  }

  public void insertManagementTeam(long id, long tenantId, String teamCode, String teamName) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO management_team (id, tenant_id, team_code, team_name, status) VALUES (?, ?, ?, ?, 'ACTIVE')")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, teamCode);
      ps.setString(4, teamName);
      ps.executeUpdate();
    }
  }

  public void insertTeamMember(
      long id, long tenantId, long teamId, long membershipId, String roleCode,
      Instant effectiveFrom, Instant effectiveTo) throws SQLException {
    String sql = "INSERT INTO management_team_member "
        + "(id, tenant_id, team_id, membership_id, role_code, effective_from, effective_to, status) "
        + "VALUES (?, ?, ?, ?, ?, ?, ?, 'ACTIVE')";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setLong(3, teamId);
      ps.setLong(4, membershipId);
      ps.setString(5, roleCode);
      ps.setTimestamp(6, Timestamp.from(effectiveFrom));
      ps.setTimestamp(7, effectiveTo == null ? null : Timestamp.from(effectiveTo));
      ps.executeUpdate();
    }
  }

  public void insertTeamResourceRelation(
      long id, long tenantId, long teamId, String resourceType, long resourceId,
      String relationType, Instant effectiveFrom, Instant effectiveTo) throws SQLException {
    String sql = "INSERT INTO team_resource_relation "
        + "(id, tenant_id, team_id, resource_type, resource_id, relation_type, effective_from, effective_to) "
        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setLong(3, teamId);
      ps.setString(4, resourceType);
      ps.setLong(5, resourceId);
      ps.setString(6, relationType);
      ps.setTimestamp(7, Timestamp.from(effectiveFrom));
      ps.setTimestamp(8, effectiveTo == null ? null : Timestamp.from(effectiveTo));
      ps.executeUpdate();
    }
  }

  public void insertResourceAcl(
      long id, long tenantId, String principalType, long principalId,
      String resourceType, long resourceId, String permissionCode,
      Instant effectiveFrom, Instant effectiveTo) throws SQLException {
    String sql = "INSERT INTO resource_acl "
        + "(id, tenant_id, principal_type, principal_id, resource_type, resource_id, permission_code, effective_from, effective_to) "
        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, principalType);
      ps.setLong(4, principalId);
      ps.setString(5, resourceType);
      ps.setLong(6, resourceId);
      ps.setString(7, permissionCode);
      ps.setTimestamp(8, Timestamp.from(effectiveFrom));
      ps.setTimestamp(9, effectiveTo == null ? null : Timestamp.from(effectiveTo));
      ps.executeUpdate();
    }
  }

  public void insertOwnershipHistory(
      long id, long tenantId, String businessType, long businessId,
      Long oldOwnerId, Long newOwnerId, String reason, long changedBy, Instant changedAt) throws SQLException {
    String sql = "INSERT INTO ownership_history "
        + "(id, tenant_id, business_type, business_id, old_owner_id, new_owner_id, reason, changed_by, changed_at) "
        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, businessType);
      ps.setLong(4, businessId);
      if (oldOwnerId == null) {
        ps.setNull(5, Types.BIGINT);
      } else {
        ps.setLong(5, oldOwnerId);
      }
      if (newOwnerId == null) {
        ps.setNull(6, Types.BIGINT);
      } else {
        ps.setLong(6, newOwnerId);
      }
      ps.setString(7, reason);
      ps.setLong(8, changedBy);
      ps.setTimestamp(9, Timestamp.from(changedAt));
      ps.executeUpdate();
    }
  }

  public List<Long> findSubtreeOrgIds(long tenantId, long orgId) throws SQLException {
    Optional<OrgUnit> root = findOrgUnit(tenantId, orgId);
    if (root.isEmpty()) {
      return List.of();
    }
    String cleanPrefix = root.get().path().endsWith("/") ? root.get().path() : root.get().path() + "/";
    String sql = "SELECT id FROM organization_unit "
        + "WHERE tenant_id = ? AND status = 'ACTIVE' AND (id = ? OR path LIKE ?) ORDER BY id ASC";
    List<Long> ids = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, tenantId);
      ps.setLong(2, orgId);
      ps.setString(3, cleanPrefix + "%");
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          ids.add(rs.getLong("id"));
        }
      }
    }
    return List.copyOf(ids);
  }

  public List<Long> findActiveTeamIdsForMembership(long tenantId, long membershipId, Instant now) throws SQLException {
    String sql = "SELECT DISTINCT m.team_id FROM management_team_member m "
        + "INNER JOIN management_team t ON t.id = m.team_id AND t.tenant_id = m.tenant_id AND t.status = 'ACTIVE' "
        + "WHERE m.tenant_id = ? AND m.membership_id = ? AND m.status = 'ACTIVE' "
        + "AND m.effective_from <= ? AND (m.effective_to IS NULL OR m.effective_to > ?) "
        + "ORDER BY m.team_id ASC";
    Timestamp ts = Timestamp.from(now);
    List<Long> ids = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, tenantId);
      ps.setLong(2, membershipId);
      ps.setTimestamp(3, ts);
      ps.setTimestamp(4, ts);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          ids.add(rs.getLong("team_id"));
        }
      }
    }
    return List.copyOf(ids);
  }

  public boolean hasTeamResourceAccess(
      long tenantId, long membershipId, String resourceType, long resourceId, Instant now) throws SQLException {
    String sql = "SELECT 1 FROM management_team_member m "
        + "INNER JOIN management_team t ON t.id = m.team_id AND t.tenant_id = m.tenant_id AND t.status = 'ACTIVE' "
        + "INNER JOIN team_resource_relation r ON r.team_id = m.team_id AND r.tenant_id = m.tenant_id "
        + "WHERE m.tenant_id = ? AND m.membership_id = ? AND m.status = 'ACTIVE' "
        + "AND m.effective_from <= ? AND (m.effective_to IS NULL OR m.effective_to > ?) "
        + "AND r.resource_type = ? AND r.resource_id = ? "
        + "AND r.effective_from <= ? AND (r.effective_to IS NULL OR r.effective_to > ?) "
        + "LIMIT 1";
    Timestamp ts = Timestamp.from(now);
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, tenantId);
      ps.setLong(2, membershipId);
      ps.setTimestamp(3, ts);
      ps.setTimestamp(4, ts);
      ps.setString(5, resourceType);
      ps.setLong(6, resourceId);
      ps.setTimestamp(7, ts);
      ps.setTimestamp(8, ts);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next();
      }
    }
  }

  public boolean hasResourceAclGrant(
      long tenantId, long membershipId, String resourceType, long resourceId,
      String permissionCode, Instant now) throws SQLException {
    String sql = "SELECT 1 FROM resource_acl a "
        + "WHERE a.tenant_id = ? AND a.resource_type = ? AND a.resource_id = ? AND a.permission_code = ? "
        + "AND a.effective_from <= ? AND (a.effective_to IS NULL OR a.effective_to > ?) "
        + "AND ((a.principal_type = 'MEMBERSHIP' AND a.principal_id = ?) "
        + "  OR (a.principal_type = 'TEAM' AND a.principal_id IN ("
        + "      SELECT m.team_id FROM management_team_member m "
        + "      WHERE m.tenant_id = ? AND m.membership_id = ? AND m.status = 'ACTIVE' "
        + "      AND m.effective_from <= ? AND (m.effective_to IS NULL OR m.effective_to > ?)))) "
        + "LIMIT 1";
    Timestamp ts = Timestamp.from(now);
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, tenantId);
      ps.setString(2, resourceType);
      ps.setLong(3, resourceId);
      ps.setString(4, permissionCode);
      ps.setTimestamp(5, ts);
      ps.setTimestamp(6, ts);
      ps.setLong(7, membershipId);
      ps.setLong(8, tenantId);
      ps.setLong(9, membershipId);
      ps.setTimestamp(10, ts);
      ps.setTimestamp(11, ts);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next();
      }
    }
  }

  private static OrgUnit mapOrg(ResultSet rs) throws SQLException {
    long parentRaw = rs.getLong("parent_id");
    Long parentId = rs.wasNull() ? null : parentRaw;
    return new OrgUnit(
        rs.getLong("id"),
        rs.getLong("tenant_id"),
        parentId,
        rs.getString("org_code"),
        rs.getString("org_name"),
        rs.getString("org_type"),
        rs.getString("path"),
        rs.getInt("level_no"),
        rs.getString("status")
    );
  }
}
