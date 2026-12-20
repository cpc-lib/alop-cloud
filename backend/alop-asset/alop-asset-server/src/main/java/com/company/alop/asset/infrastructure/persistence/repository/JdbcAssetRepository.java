package com.company.alop.asset.infrastructure.persistence.repository;

import com.company.alop.framework.datascope.DataScopeContext;
import com.company.alop.framework.datascope.DataScopeContextHolder;
import com.company.alop.framework.datascope.DataScopeSqlBuilder;
import com.company.alop.framework.datascope.DataScopeTargetResolver;
import com.company.alop.framework.datascope.DataScopeType;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import javax.sql.DataSource;

/**
 * Lock-free, tenant-scoped JDBC repository for Asset, Space, ResourceUnit,
 * ResourceConflictGroup, and RenovationOrder availability guards.
 */
public class JdbcAssetRepository {

  private final DataSource dataSource;
  private final DataScopeTargetResolver targetResolver;

  public JdbcAssetRepository(DataSource dataSource) {
    this(dataSource, null);
  }

  public JdbcAssetRepository(DataSource dataSource, DataScopeTargetResolver targetResolver) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.targetResolver = targetResolver;
  }

  public record AssetRecord(
      long id, long tenantId, String assetCode, String assetName, String assetType,
      String ownershipType, String operationMode, String status, Long managementTeamId, int version) {
  }

  public record SpaceRecord(
      long id, long tenantId, long assetId, Long parentSpaceId, String spaceCode,
      String spaceName, String spaceType, int levelNo, String status) {
  }

  public record ResourceUnitRecord(
      long id, long tenantId, long assetId, Long spaceId, String resourceCode, String resourceName,
      String resourceType, BigDecimal area, Integer capacity, boolean rentable, boolean sellable,
      String physicalStatus, String saleStatus, int version) {
  }

  public record OfferingRecord(
      long id, long tenantId, long resourceUnitId, String offeringType, String currency,
      BigDecimal basePrice, BigDecimal guidancePrice, BigDecimal minimumPrice,
      Instant validFrom, Instant validTo, Long minDurationMinutes, Long maxDurationMinutes, String status) {
  }

  public void insertAsset(AssetRecord asset, long actorUserId, Instant now) throws SQLException {
    String sql = "INSERT INTO asset "
        + "(id, tenant_id, asset_code, asset_name, asset_type, ownership_type, operation_mode, status, "
        + "management_team_id, created_by, created_at, updated_by, updated_at, version, deleted) "
        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, asset.id());
      ps.setLong(2, asset.tenantId());
      ps.setString(3, asset.assetCode());
      ps.setString(4, asset.assetName());
      ps.setString(5, asset.assetType());
      ps.setString(6, asset.ownershipType());
      ps.setString(7, asset.operationMode());
      ps.setString(8, asset.status());
      if (asset.managementTeamId() == null) {
        ps.setNull(9, Types.BIGINT);
      } else {
        ps.setLong(9, asset.managementTeamId());
      }
      ps.setLong(10, actorUserId);
      ps.setTimestamp(11, Timestamp.from(now));
      ps.setLong(12, actorUserId);
      ps.setTimestamp(13, Timestamp.from(now));
      ps.setInt(14, asset.version());
      ps.executeUpdate();
    }
  }

  public Optional<AssetRecord> findAsset(long tenantId, long assetId) throws SQLException {
    StringBuilder sql = new StringBuilder(
        "SELECT id, tenant_id, asset_code, asset_name, asset_type, ownership_type, operation_mode, "
            + "status, management_team_id, version FROM asset WHERE tenant_id = ? AND id = ? AND deleted = 0");
    List<Object> params = new ArrayList<>();
    params.add(tenantId);
    params.add(assetId);
    DataScopeContext ds = DataScopeContextHolder.get().orElse(null);
    if (ds != null && ds.tenantId() == tenantId) {
      List<Long> allowedOrgIds = List.of();
      List<Long> allowedTeamIds = List.of();
      if (targetResolver != null && (ds.scopeType() == DataScopeType.ORG_ONLY
          || ds.scopeType() == DataScopeType.ORG_AND_SUB
          || ds.scopeType() == DataScopeType.TEAM)) {
        DataScopeTargetResolver.ResolvedTargets resolved = targetResolver.resolve(ds);
        if (resolved != null) {
          allowedOrgIds = resolved.allowedOrgIds();
          allowedTeamIds = resolved.allowedTeamIds();
        }
      }
      DataScopeSqlBuilder.SqlPredicate pred = DataScopeSqlBuilder.buildScopedPredicate(
          ds, null, "management_team_id", "created_by", allowedOrgIds, allowedTeamIds);
      sql.append(" AND ").append(pred.sql());
      params.addAll(pred.params());
    }
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql.toString())) {
      for (int i = 0; i < params.size(); i++) {
        ps.setObject(i + 1, params.get(i));
      }
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          return Optional.empty();
        }
        long teamRaw = rs.getLong("management_team_id");
        Long teamId = rs.wasNull() ? null : teamRaw;
        return Optional.of(new AssetRecord(
            rs.getLong("id"), rs.getLong("tenant_id"), rs.getString("asset_code"),
            rs.getString("asset_name"), rs.getString("asset_type"), rs.getString("ownership_type"),
            rs.getString("operation_mode"), rs.getString("status"), teamId, rs.getInt("version")));
      }
    }
  }

  public boolean compareAndSubmitAsset(long tenantId, long assetId, int expectedVersion, long actorUserId, Instant now)
      throws SQLException {
    String sql = "UPDATE asset SET status = 'ACTIVE', version = version + 1, updated_by = ?, updated_at = ? "
        + "WHERE tenant_id = ? AND id = ? AND status = 'DRAFT' AND version = ? AND deleted = 0";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, actorUserId);
      ps.setTimestamp(2, Timestamp.from(now));
      ps.setLong(3, tenantId);
      ps.setLong(4, assetId);
      ps.setInt(5, expectedVersion);
      return ps.executeUpdate() == 1;
    }
  }

  public void insertSpace(SpaceRecord space, Instant now) throws SQLException {
    String sql = "INSERT INTO asset_space "
        + "(id, tenant_id, asset_id, parent_space_id, space_code, space_name, space_type, level_no, "
        + "sort_order, status, created_at, updated_at, version, deleted) "
        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?, 0, 0)";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, space.id());
      ps.setLong(2, space.tenantId());
      ps.setLong(3, space.assetId());
      if (space.parentSpaceId() == null) {
        ps.setNull(4, Types.BIGINT);
      } else {
        ps.setLong(4, space.parentSpaceId());
      }
      ps.setString(5, space.spaceCode());
      ps.setString(6, space.spaceName());
      ps.setString(7, space.spaceType());
      ps.setInt(8, space.levelNo());
      ps.setString(9, space.status());
      ps.setTimestamp(10, Timestamp.from(now));
      ps.setTimestamp(11, Timestamp.from(now));
      ps.executeUpdate();
    }
  }

  public Optional<SpaceRecord> findSpace(long tenantId, long spaceId) throws SQLException {
    String sql = "SELECT id, tenant_id, asset_id, parent_space_id, space_code, space_name, space_type, level_no, status "
        + "FROM asset_space WHERE tenant_id = ? AND id = ? AND deleted = 0";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, tenantId);
      ps.setLong(2, spaceId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          return Optional.empty();
        }
        long parentRaw = rs.getLong("parent_space_id");
        Long parentId = rs.wasNull() ? null : parentRaw;
        return Optional.of(new SpaceRecord(
            rs.getLong("id"), rs.getLong("tenant_id"), rs.getLong("asset_id"), parentId,
            rs.getString("space_code"), rs.getString("space_name"), rs.getString("space_type"),
            rs.getInt("level_no"), rs.getString("status")));
      }
    }
  }

  public void insertResourceUnit(ResourceUnitRecord unit, Instant now) throws SQLException {
    String sql = "INSERT INTO resource_unit "
        + "(id, tenant_id, asset_id, space_id, resource_code, resource_name, resource_type, area, capacity, "
        + "rentable, sellable, physical_status, sale_status, version, deleted, created_at, updated_at) "
        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?)";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, unit.id());
      ps.setLong(2, unit.tenantId());
      ps.setLong(3, unit.assetId());
      if (unit.spaceId() == null) {
        ps.setNull(4, Types.BIGINT);
      } else {
        ps.setLong(4, unit.spaceId());
      }
      ps.setString(5, unit.resourceCode());
      ps.setString(6, unit.resourceName());
      ps.setString(7, unit.resourceType());
      ps.setBigDecimal(8, unit.area());
      if (unit.capacity() == null) {
        ps.setNull(9, Types.INTEGER);
      } else {
        ps.setInt(9, unit.capacity());
      }
      ps.setInt(10, unit.rentable() ? 1 : 0);
      ps.setInt(11, unit.sellable() ? 1 : 0);
      ps.setString(12, unit.physicalStatus());
      ps.setString(13, unit.saleStatus());
      ps.setInt(14, unit.version());
      ps.setTimestamp(15, Timestamp.from(now));
      ps.setTimestamp(16, Timestamp.from(now));
      ps.executeUpdate();
    }
  }

  public Optional<ResourceUnitRecord> findResourceUnit(long tenantId, long resourceUnitId) throws SQLException {
    String sql = "SELECT id, tenant_id, asset_id, space_id, resource_code, resource_name, resource_type, "
        + "area, capacity, rentable, sellable, physical_status, sale_status, version "
        + "FROM resource_unit WHERE tenant_id = ? AND id = ? AND deleted = 0";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, tenantId);
      ps.setLong(2, resourceUnitId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          return Optional.empty();
        }
        long spaceRaw = rs.getLong("space_id");
        Long spaceId = rs.wasNull() ? null : spaceRaw;
        int capRaw = rs.getInt("capacity");
        Integer cap = rs.wasNull() ? null : capRaw;
        return Optional.of(new ResourceUnitRecord(
            rs.getLong("id"), rs.getLong("tenant_id"), rs.getLong("asset_id"), spaceId,
            rs.getString("resource_code"), rs.getString("resource_name"), rs.getString("resource_type"),
            rs.getBigDecimal("area"), cap, rs.getInt("rentable") == 1, rs.getInt("sellable") == 1,
            rs.getString("physical_status"), rs.getString("sale_status"), rs.getInt("version")));
      }
    }
  }

  public void insertConflictGroup(long id, long tenantId, String groupCode, String groupType, String name)
      throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO resource_conflict_group (id, tenant_id, group_code, group_type, name, status) "
                 + "VALUES (?, ?, ?, ?, ?, 'ACTIVE')")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, groupCode);
      ps.setString(4, groupType);
      ps.setString(5, name);
      ps.executeUpdate();
    }
  }

  public void addConflictGroupMember(long tenantId, long groupId, long resourceUnitId) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO resource_conflict_group_member (tenant_id, group_id, resource_unit_id) VALUES (?, ?, ?)")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, groupId);
      ps.setLong(3, resourceUnitId);
      ps.executeUpdate();
    }
  }

  public Set<Long> findConflictingResourceIds(long tenantId, long resourceUnitId) throws SQLException {
    Set<Long> ids = new LinkedHashSet<>();
    ids.add(resourceUnitId);
    String sql = "SELECT DISTINCT m2.resource_unit_id "
        + "FROM resource_conflict_group_member m1 "
        + "INNER JOIN resource_conflict_group g ON g.id = m1.group_id AND g.tenant_id = m1.tenant_id AND g.status = 'ACTIVE' "
        + "INNER JOIN resource_conflict_group_member m2 ON m2.group_id = m1.group_id AND m2.tenant_id = m1.tenant_id "
        + "WHERE m1.tenant_id = ? AND m1.resource_unit_id = ?";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, tenantId);
      ps.setLong(2, resourceUnitId);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          ids.add(rs.getLong("resource_unit_id"));
        }
      }
    }
    return Set.copyOf(ids);
  }

  public void insertRenovationOrder(
      long id, long tenantId, String renovationNo, long resourceUnitId,
      Instant startTime, Instant endTime, String reason) throws SQLException {
    String sql = "INSERT INTO renovation_order "
        + "(id, tenant_id, renovation_no, resource_unit_id, start_time, end_time, status, reason) "
        + "VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE', ?)";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, renovationNo);
      ps.setLong(4, resourceUnitId);
      ps.setTimestamp(5, Timestamp.from(startTime));
      ps.setTimestamp(6, Timestamp.from(endTime));
      ps.setString(7, reason);
      ps.executeUpdate();
    }
  }

  public Optional<OfferingRecord> findOffering(long tenantId, long offeringId) throws SQLException {
    String sql = "SELECT id, tenant_id, resource_unit_id, offering_type, currency, base_price, guidance_price, "
        + "minimum_price, valid_from, valid_to, minimum_duration_minutes, maximum_duration_minutes, status "
        + "FROM offering WHERE tenant_id = ? AND id = ?";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, tenantId);
      ps.setLong(2, offeringId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          return Optional.empty();
        }
        Timestamp vt = rs.getTimestamp("valid_to");
        long minDurRaw = rs.getLong("minimum_duration_minutes");
        Long minDur = rs.wasNull() ? null : minDurRaw;
        long maxDurRaw = rs.getLong("maximum_duration_minutes");
        Long maxDur = rs.wasNull() ? null : maxDurRaw;
        return Optional.of(new OfferingRecord(
            rs.getLong("id"), rs.getLong("tenant_id"), rs.getLong("resource_unit_id"),
            rs.getString("offering_type"), rs.getString("currency"),
            rs.getBigDecimal("base_price"), rs.getBigDecimal("guidance_price"),
            rs.getBigDecimal("minimum_price"),
            rs.getTimestamp("valid_from").toInstant(), vt == null ? null : vt.toInstant(),
            minDur, maxDur, rs.getString("status")));
      }
    }
  }

  public record SoldResourceSnapshot(long assetId, String assetCode, long resourceUnitId, int newVersion) {}

  @FunctionalInterface
  public interface SoldOutboxHook {
    void accept(Connection conn, SoldResourceSnapshot snapshot) throws SQLException;
  }

  public SoldResourceSnapshot markResourceUnitSold(
      long tenantId, long resourceUnitId, int expectedVersion, Instant now, SoldOutboxHook outboxHook)
      throws SQLException {
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        long assetId;
        String assetCode;
        boolean sellable;
        try (PreparedStatement sel = conn.prepareStatement(
            "SELECT r.asset_id, r.sellable, a.asset_code FROM resource_unit r "
                + "JOIN asset a ON a.tenant_id = r.tenant_id AND a.id = r.asset_id "
                + "WHERE r.tenant_id = ? AND r.id = ? AND r.deleted = 0 AND a.deleted = 0")) {
          sel.setLong(1, tenantId);
          sel.setLong(2, resourceUnitId);
          try (ResultSet rs = sel.executeQuery()) {
            if (!rs.next()) {
              conn.rollback();
              rolledBack = true;
              return null;
            }
            assetId = rs.getLong("asset_id");
            sellable = rs.getInt("sellable") == 1;
            assetCode = rs.getString("asset_code");
          }
        }
        if (!sellable) {
          conn.rollback();
          rolledBack = true;
          throw new IllegalStateException("RESOURCE_NOT_SELLABLE");
        }
        int updated;
        try (PreparedStatement upd = conn.prepareStatement(
            "UPDATE resource_unit SET sale_status = 'SOLD', version = version + 1, updated_at = ? "
                + "WHERE tenant_id = ? AND id = ? AND deleted = 0 AND sellable = 1 "
                + "AND sale_status <> 'SOLD' AND version = ?")) {
          upd.setTimestamp(1, Timestamp.from(now));
          upd.setLong(2, tenantId);
          upd.setLong(3, resourceUnitId);
          upd.setInt(4, expectedVersion);
          updated = upd.executeUpdate();
        }
        if (updated != 1) {
          conn.rollback();
          rolledBack = true;
          throw new IllegalStateException("OPTIMISTIC_LOCK_CONFLICT");
        }
        SoldResourceSnapshot snapshot = new SoldResourceSnapshot(assetId, assetCode, resourceUnitId, expectedVersion + 1);
        if (outboxHook != null) {
          outboxHook.accept(conn, snapshot);
        }
        conn.commit();
        committed = true;
        return snapshot;
      } catch (SQLException | RuntimeException | Error ex) {
        if (!rolledBack) {
          try { conn.rollback(); rolledBack = true; } catch (SQLException rbEx) { ex.addSuppressed(rbEx); }
        }
        throw ex;
      } finally {
        if (committed || rolledBack) {
          try { conn.setAutoCommit(prev); } catch (SQLException ignored) {}
        }
      }
    }
  }

  public boolean compareAndUpdateSaleStatus(
      long tenantId, long resourceUnitId, String expectedStatus, String targetStatus, int expectedVersion, Instant now)
      throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement upd = conn.prepareStatement(
             "UPDATE resource_unit SET sale_status = ?, version = version + 1, updated_at = ? "
                 + "WHERE tenant_id = ? AND id = ? AND deleted = 0 AND sellable = 1 "
                 + "AND sale_status = ? AND version = ?")) {
      upd.setString(1, targetStatus);
      upd.setTimestamp(2, Timestamp.from(now));
      upd.setLong(3, tenantId);
      upd.setLong(4, resourceUnitId);
      upd.setString(5, expectedStatus);
      upd.setInt(6, expectedVersion);
      return upd.executeUpdate() == 1;
    }
  }

  public boolean hasOverlappingActiveRenovation(
      long tenantId, Set<Long> resourceIds, Instant startTime, Instant endTime) throws SQLException {
    if (resourceIds == null || resourceIds.isEmpty()) {
      return false;
    }
    List<Long> idList = new ArrayList<>(resourceIds);
    String placeholders = String.join(", ", Collections.nCopies(idList.size(), "?"));
    String sql = "SELECT 1 FROM renovation_order "
        + "WHERE tenant_id = ? AND status IN ('SCHEDULED', 'ACTIVE', 'IN_PROGRESS') "
        + "AND resource_unit_id IN (" + placeholders + ") "
        + "AND start_time < ? AND end_time > ? LIMIT 1";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      int idx = 1;
      ps.setLong(idx++, tenantId);
      for (Long id : idList) {
        ps.setLong(idx++, id);
      }
      ps.setTimestamp(idx++, Timestamp.from(endTime));
      ps.setTimestamp(idx, Timestamp.from(startTime));
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next();
      }
    }
  }
}
