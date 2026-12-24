package com.company.alop.asset.infrastructure.persistence.repository;

import com.company.alop.asset.infrastructure.persistence.mapper.AssetMapper;
import com.company.alop.framework.datascope.DataScopeContext;
import com.company.alop.framework.datascope.DataScopeContextHolder;
import com.company.alop.framework.datascope.DataScopeTargetResolver;
import com.company.alop.framework.datascope.DataScopeType;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free, tenant-scoped MyBatis-Plus + XML repository for Asset, Space, ResourceUnit,
 * ResourceConflictGroup, and RenovationOrder availability guards.
 */
public class JdbcAssetRepository {

  private final SqlSessionFactory sqlSessionFactory;
  private final DataScopeTargetResolver targetResolver;

  public JdbcAssetRepository(DataSource dataSource) {
    this(dataSource, null);
  }

  public JdbcAssetRepository(DataSource dataSource, DataScopeTargetResolver targetResolver) {
    this(
        MybatisSqlSessionFactoryHelper.build(
            Objects.requireNonNull(dataSource, "dataSource must not be null"),
            List.of(AssetMapper.class),
            List.of("mapper/AssetMapper.xml")),
        targetResolver);
  }

  public JdbcAssetRepository(SqlSessionFactory sqlSessionFactory, DataScopeTargetResolver targetResolver) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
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

  public record ListingProfileRecord(
      long resourceUnitId, long tenantId, String cityCode, String cityName,
      BigDecimal monthlyRent, String orientation, Integer distanceMeters,
      String nearbyLandmark, String districtName,
      BigDecimal longitude, BigDecimal latitude, String highlights,
      String listingStatus, long dataVersion) {
    public ListingProfileRecord(
        long resourceUnitId, long tenantId, String cityCode, String cityName,
        BigDecimal monthlyRent, String orientation, Integer distanceMeters,
        String nearbyLandmark, String districtName,
        BigDecimal longitude, BigDecimal latitude, String highlights) {
      this(resourceUnitId, tenantId, cityCode, cityName, monthlyRent, orientation,
          distanceMeters, nearbyLandmark, districtName, longitude, latitude, highlights, "PUBLISHED", 1L);
    }
  }

  @FunctionalInterface
  public interface ListingOutboxHook {
    void accept(Connection conn, ListingProfileRecord persisted) throws SQLException;
  }

  public record OfferingRecord(
      long id, long tenantId, long resourceUnitId, String offeringType, String currency,
      BigDecimal basePrice, BigDecimal guidancePrice, BigDecimal minimumPrice,
      Instant validFrom, Instant validTo, Long minDurationMinutes, Long maxDurationMinutes, String status) {
  }

  public void insertAsset(AssetRecord asset, long actorUserId, Instant now) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(AssetMapper.class).insertAsset(
          asset.id(), asset.tenantId(), asset.assetCode(), asset.assetName(), asset.assetType(),
          asset.ownershipType(), asset.operationMode(), asset.status(), asset.managementTeamId(),
          actorUserId, toUtc(now), asset.version());
    }
  }

  public Optional<AssetRecord> findAsset(long tenantId, long assetId) throws SQLException {
    String scopeType = null;
    Long actorUserId = null;
    List<Long> allowedTeamIds = List.of();
    DataScopeContext ds = DataScopeContextHolder.get().orElse(null);
    if (ds != null && ds.tenantId() == tenantId) {
      scopeType = ds.scopeType().name();
      actorUserId = ds.userId();
      if (targetResolver != null && (ds.scopeType() == DataScopeType.ORG_ONLY
          || ds.scopeType() == DataScopeType.ORG_AND_SUB
          || ds.scopeType() == DataScopeType.TEAM)) {
        DataScopeTargetResolver.ResolvedTargets resolved = targetResolver.resolve(ds);
        if (resolved != null && resolved.allowedTeamIds() != null) {
          allowedTeamIds = resolved.allowedTeamIds();
        }
      }
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> r = session.getMapper(AssetMapper.class)
          .findAsset(tenantId, assetId, scopeType, actorUserId, allowedTeamIds);
      if (r == null) {
        return Optional.empty();
      }
      return Optional.of(new AssetRecord(
          toLong(col(r, "id")), toLong(col(r, "tenant_id")), toStr(col(r, "asset_code")),
          toStr(col(r, "asset_name")), toStr(col(r, "asset_type")), toStr(col(r, "ownership_type")),
          toStr(col(r, "operation_mode")), toStr(col(r, "status")), toLongObj(col(r, "management_team_id")),
          toInt(col(r, "version"))));
    }
  }

  public boolean compareAndSubmitAsset(long tenantId, long assetId, int expectedVersion, long actorUserId, Instant now)
      throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(AssetMapper.class)
          .compareAndSubmitAsset(tenantId, assetId, expectedVersion, actorUserId, toUtc(now)) == 1;
    }
  }

  public void insertSpace(SpaceRecord space, Instant now) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(AssetMapper.class).insertSpace(
          space.id(), space.tenantId(), space.assetId(), space.parentSpaceId(),
          space.spaceCode(), space.spaceName(), space.spaceType(), space.levelNo(),
          space.status(), toUtc(now));
    }
  }

  public Optional<SpaceRecord> findSpace(long tenantId, long spaceId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> r = session.getMapper(AssetMapper.class).findSpace(tenantId, spaceId);
      if (r == null) {
        return Optional.empty();
      }
      return Optional.of(new SpaceRecord(
          toLong(col(r, "id")), toLong(col(r, "tenant_id")), toLong(col(r, "asset_id")),
          toLongObj(col(r, "parent_space_id")), toStr(col(r, "space_code")),
          toStr(col(r, "space_name")), toStr(col(r, "space_type")),
          toInt(col(r, "level_no")), toStr(col(r, "status"))));
    }
  }

  public void insertResourceUnit(ResourceUnitRecord unit, Instant now) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(AssetMapper.class).insertResourceUnit(
          unit.id(), unit.tenantId(), unit.assetId(), unit.spaceId(),
          unit.resourceCode(), unit.resourceName(), unit.resourceType(),
          unit.area(), unit.capacity(), unit.rentable() ? 1 : 0, unit.sellable() ? 1 : 0,
          unit.physicalStatus(), unit.saleStatus(), unit.version(), toUtc(now));
    }
  }

  public ListingProfileRecord upsertListingProfile(ListingProfileRecord profile, Instant now) throws SQLException {
    return upsertListingProfile(profile, now, null);
  }

  public ListingProfileRecord upsertListingProfile(
      ListingProfileRecord profile, Instant now, ListingOutboxHook outboxHook) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        AssetMapper mapper = session.getMapper(AssetMapper.class);
        Map<String, Object> existing = mapper.findListingProfile(profile.tenantId(), profile.resourceUnitId());
        long nextVersion = existing == null ? 1L : toLong(col(existing, "data_version")) + 1L;
        String status = (profile.listingStatus() == null || profile.listingStatus().isBlank())
            ? "PUBLISHED" : profile.listingStatus().trim().toUpperCase(Locale.ROOT);
        ListingProfileRecord persisted = new ListingProfileRecord(
            profile.resourceUnitId(), profile.tenantId(), profile.cityCode(), profile.cityName(),
            profile.monthlyRent(), profile.orientation(), profile.distanceMeters(),
            profile.nearbyLandmark(), profile.districtName(),
            profile.longitude(), profile.latitude(), profile.highlights(),
            status, nextVersion);
        if (existing == null) {
          mapper.insertListingProfile(
              persisted.resourceUnitId(), persisted.tenantId(), persisted.cityCode(), persisted.cityName(),
              persisted.monthlyRent(), persisted.orientation(),
              persisted.distanceMeters(), persisted.nearbyLandmark(), persisted.districtName(),
              persisted.longitude(), persisted.latitude(), persisted.highlights(),
              persisted.listingStatus(), persisted.dataVersion(), toUtc(now));
        } else {
          mapper.updateListingProfile(
              persisted.resourceUnitId(), persisted.tenantId(), persisted.cityCode(), persisted.cityName(),
              persisted.monthlyRent(), persisted.orientation(),
              persisted.distanceMeters(), persisted.nearbyLandmark(), persisted.districtName(),
              persisted.longitude(), persisted.latitude(), persisted.highlights(),
              persisted.listingStatus(), persisted.dataVersion(), toUtc(now));
        }
        if (outboxHook != null) {
          outboxHook.accept(session.getConnection(), persisted);
        }
        session.commit();
        committed = true;
        return persisted;
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  public Optional<ListingProfileRecord> markListingOffline(
      long tenantId, long resourceUnitId, Instant now, ListingOutboxHook outboxHook) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        AssetMapper mapper = session.getMapper(AssetMapper.class);
        Map<String, Object> existing = mapper.findListingProfile(tenantId, resourceUnitId);
        if (existing == null) {
          return Optional.empty();
        }
        int updated = mapper.markListingOffline(tenantId, resourceUnitId, toUtc(now));
        if (updated != 1) {
          return Optional.empty();
        }
        long nextVersion = toLong(col(existing, "data_version")) + 1L;
        ListingProfileRecord persisted = new ListingProfileRecord(
            resourceUnitId, tenantId,
            toStr(col(existing, "city_code")), toStr(col(existing, "city_name")),
            toDecimal(col(existing, "monthly_rent")), toStr(col(existing, "orientation")),
            toIntObj(col(existing, "distance_meters")), toStr(col(existing, "nearby_landmark")),
            toStr(col(existing, "district_name")),
            toDecimal(col(existing, "longitude")), toDecimal(col(existing, "latitude")),
            toStr(col(existing, "highlights")), "OFFLINE", nextVersion);
        if (outboxHook != null) {
          outboxHook.accept(session.getConnection(), persisted);
        }
        session.commit();
        committed = true;
        return Optional.of(persisted);
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  public Optional<ResourceUnitRecord> findResourceUnit(long tenantId, long resourceUnitId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> r = session.getMapper(AssetMapper.class).findResourceUnit(tenantId, resourceUnitId);
      if (r == null) {
        return Optional.empty();
      }
      return Optional.of(new ResourceUnitRecord(
          toLong(col(r, "id")), toLong(col(r, "tenant_id")), toLong(col(r, "asset_id")),
          toLongObj(col(r, "space_id")), toStr(col(r, "resource_code")),
          toStr(col(r, "resource_name")), toStr(col(r, "resource_type")),
          toDecimal(col(r, "area")), toIntObj(col(r, "capacity")),
          toInt(col(r, "rentable")) == 1, toInt(col(r, "sellable")) == 1,
          toStr(col(r, "physical_status")), toStr(col(r, "sale_status")), toInt(col(r, "version"))));
    }
  }

  public void insertConflictGroup(long id, long tenantId, String groupCode, String groupType, String name)
      throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(AssetMapper.class).insertConflictGroup(id, tenantId, groupCode, groupType, name);
    }
  }

  public void addConflictGroupMember(long tenantId, long groupId, long resourceUnitId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(AssetMapper.class).insertConflictGroupMember(tenantId, groupId, resourceUnitId);
    }
  }

  public Set<Long> findConflictingResourceIds(long tenantId, long resourceUnitId) throws SQLException {
    Set<Long> ids = new LinkedHashSet<>();
    ids.add(resourceUnitId);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      ids.addAll(session.getMapper(AssetMapper.class).findConflictingResourceIds(tenantId, resourceUnitId));
    }
    return Set.copyOf(ids);
  }

  public void insertRenovationOrder(
      long id, long tenantId, String renovationNo, long resourceUnitId,
      Instant startTime, Instant endTime, String reason) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(AssetMapper.class).insertRenovationOrder(
          id, tenantId, renovationNo, resourceUnitId, toUtc(startTime), toUtc(endTime), reason);
    }
  }

  public Optional<OfferingRecord> findOffering(long tenantId, long offeringId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> r = session.getMapper(AssetMapper.class).findOffering(tenantId, offeringId);
      if (r == null) {
        return Optional.empty();
      }
      return Optional.of(new OfferingRecord(
          toLong(col(r, "id")), toLong(col(r, "tenant_id")), toLong(col(r, "resource_unit_id")),
          toStr(col(r, "offering_type")), toStr(col(r, "currency")),
          toDecimal(col(r, "base_price")), toDecimal(col(r, "guidance_price")),
          toDecimal(col(r, "minimum_price")),
          toInstant(col(r, "valid_from")), toInstant(col(r, "valid_to")),
          toLongObj(col(r, "minimum_duration_minutes")), toLongObj(col(r, "maximum_duration_minutes")),
          toStr(col(r, "status"))));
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
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        AssetMapper mapper = session.getMapper(AssetMapper.class);
        Map<String, Object> r = mapper.findResourceWithAssetForSale(tenantId, resourceUnitId);
        if (r == null) {
          session.rollback();
          return null;
        }
        long assetId = toLong(col(r, "asset_id"));
        boolean sellable = toInt(col(r, "sellable")) == 1;
        String assetCode = toStr(col(r, "asset_code"));
        if (!sellable) {
          session.rollback();
          throw new IllegalStateException("RESOURCE_NOT_SELLABLE");
        }
        if (mapper.markResourceUnitSold(tenantId, resourceUnitId, expectedVersion, toUtc(now)) != 1) {
          session.rollback();
          throw new IllegalStateException("OPTIMISTIC_LOCK_CONFLICT");
        }
        SoldResourceSnapshot snapshot = new SoldResourceSnapshot(assetId, assetCode, resourceUnitId, expectedVersion + 1);
        if (outboxHook != null) {
          outboxHook.accept(session.getConnection(), snapshot);
        }
        session.commit();
        committed = true;
        return snapshot;
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  public boolean compareAndUpdateSaleStatus(
      long tenantId, long resourceUnitId, String expectedStatus, String targetStatus, int expectedVersion, Instant now)
      throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(AssetMapper.class).compareAndUpdateSaleStatus(
          tenantId, resourceUnitId, expectedStatus, targetStatus, expectedVersion, toUtc(now)) == 1;
    }
  }

  public boolean hasOverlappingActiveRenovation(
      long tenantId, Set<Long> resourceIds, Instant startTime, Instant endTime) throws SQLException {
    if (resourceIds == null || resourceIds.isEmpty()) {
      return false;
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(AssetMapper.class)
          .findOverlappingActiveRenovation(tenantId, resourceIds, toUtc(startTime), toUtc(endTime)) != null;
    }
  }

  private static LocalDateTime toUtc(Instant instant) {
    return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static Object col(Map<String, Object> row, String name) {
    if (row.containsKey(name)) return row.get(name);
    String upper = name.toUpperCase(Locale.ROOT);
    if (row.containsKey(upper)) return row.get(upper);
    return row.get(name.toLowerCase(Locale.ROOT));
  }

  private static long toLong(Object val) {
    return val instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(val));
  }

  private static Long toLongObj(Object val) {
    if (val == null) return null;
    return val instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(val));
  }

  private static int toInt(Object val) {
    if (val instanceof Boolean b) return b ? 1 : 0;
    return val instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(val));
  }

  private static Integer toIntObj(Object val) {
    if (val == null) return null;
    return val instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(val));
  }

  private static String toStr(Object val) {
    return val == null ? null : String.valueOf(val);
  }

  private static BigDecimal toDecimal(Object val) {
    if (val == null) return null;
    if (val instanceof BigDecimal bd) return bd;
    return new BigDecimal(String.valueOf(val));
  }

  private static Instant toInstant(Object val) {
    if (val == null) return null;
    if (val instanceof Instant i) return i;
    if (val instanceof Timestamp ts) return ts.toInstant();
    if (val instanceof LocalDateTime ldt) return ldt.toInstant(ZoneOffset.UTC);
    return Instant.parse(String.valueOf(val));
  }
}
