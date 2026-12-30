package cc.ivera.alop.asset.infrastructure.persistence.repository;

import cc.ivera.alop.asset.infrastructure.persistence.entity.AssetRowEntity;
import cc.ivera.alop.asset.infrastructure.persistence.entity.ListingProfileRowEntity;
import cc.ivera.alop.asset.infrastructure.persistence.entity.OfferingRowEntity;
import cc.ivera.alop.asset.infrastructure.persistence.entity.ResourceUnitRowEntity;
import cc.ivera.alop.asset.infrastructure.persistence.entity.SpaceRowEntity;
import cc.ivera.alop.asset.infrastructure.persistence.mapper.AssetMapper;
import cc.ivera.alop.framework.datascope.DataScopeContext;
import cc.ivera.alop.framework.datascope.DataScopeContextHolder;
import cc.ivera.alop.framework.datascope.DataScopeTargetResolver;
import cc.ivera.alop.framework.datascope.DataScopeType;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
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
      String listingStatus, long dataVersion, String coverUrl) {
    public ListingProfileRecord(
        long resourceUnitId, long tenantId, String cityCode, String cityName,
        BigDecimal monthlyRent, String orientation, Integer distanceMeters,
        String nearbyLandmark, String districtName,
        BigDecimal longitude, BigDecimal latitude, String highlights,
        String listingStatus, long dataVersion) {
      this(resourceUnitId, tenantId, cityCode, cityName, monthlyRent, orientation,
          distanceMeters, nearbyLandmark, districtName, longitude, latitude, highlights,
          listingStatus, dataVersion, null);
    }

    public ListingProfileRecord(
        long resourceUnitId, long tenantId, String cityCode, String cityName,
        BigDecimal monthlyRent, String orientation, Integer distanceMeters,
        String nearbyLandmark, String districtName,
        BigDecimal longitude, BigDecimal latitude, String highlights) {
      this(resourceUnitId, tenantId, cityCode, cityName, monthlyRent, orientation,
          distanceMeters, nearbyLandmark, districtName, longitude, latitude, highlights,
          "PUBLISHED", 1L, null);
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
      AssetRowEntity r = session.getMapper(AssetMapper.class)
          .findAsset(tenantId, assetId, scopeType, actorUserId, allowedTeamIds);
      if (r == null) {
        return Optional.empty();
      }
      return Optional.of(new AssetRecord(
          r.getId(), r.getTenantId(), r.getAssetCode(),
          r.getAssetName(), r.getAssetType(), r.getOwnershipType(),
          r.getOperationMode(), r.getStatus(), r.getManagementTeamId(),
          r.getVersion() == null ? 0 : r.getVersion()));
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
      SpaceRowEntity r = session.getMapper(AssetMapper.class).findSpace(tenantId, spaceId);
      if (r == null) {
        return Optional.empty();
      }
      return Optional.of(new SpaceRecord(
          r.getId(), r.getTenantId(), r.getAssetId(),
          r.getParentSpaceId(), r.getSpaceCode(),
          r.getSpaceName(), r.getSpaceType(),
          r.getLevelNo() == null ? 0 : r.getLevelNo(), r.getStatus()));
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
    return inLocalTransaction((conn, mapper) -> {
      ListingProfileRowEntity existing = mapper.findListingProfile(profile.tenantId(), profile.resourceUnitId());
      long nextVersion = existing == null
          ? 1L
          : (existing.getDataVersion() == null ? 0L : existing.getDataVersion()) + 1L;
      String status = (profile.listingStatus() == null || profile.listingStatus().isBlank())
          ? "PUBLISHED" : profile.listingStatus().trim().toUpperCase(Locale.ROOT);
      String preservedCoverUrl = profile.coverUrl() != null
          ? profile.coverUrl()
          : (existing == null ? null : existing.getCoverUrl());
      ListingProfileRecord persisted = new ListingProfileRecord(
          profile.resourceUnitId(), profile.tenantId(), profile.cityCode(), profile.cityName(),
          profile.monthlyRent(), profile.orientation(), profile.distanceMeters(),
          profile.nearbyLandmark(), profile.districtName(),
          profile.longitude(), profile.latitude(), profile.highlights(),
          status, nextVersion, preservedCoverUrl);
      if (existing == null) {
        try {
          mapper.insertListingProfile(
              persisted.resourceUnitId(), persisted.tenantId(), persisted.cityCode(), persisted.cityName(),
              persisted.monthlyRent(), persisted.orientation(),
              persisted.distanceMeters(), persisted.nearbyLandmark(), persisted.districtName(),
              persisted.longitude(), persisted.latitude(), persisted.highlights(),
              persisted.listingStatus(), persisted.dataVersion(), toUtc(now));
        } catch (RuntimeException dupEx) {
          if (isDuplicateKey(dupEx)) {
            throw new cc.ivera.alop.framework.common.error.BusinessException(
                cc.ivera.alop.framework.common.error.CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
          throw dupEx;
        }
      } else {
        long expectedDataVer = existing.getDataVersion() == null ? 0L : existing.getDataVersion();
        int updated = mapper.updateListingProfile(
            persisted.resourceUnitId(), persisted.tenantId(), persisted.cityCode(), persisted.cityName(),
            persisted.monthlyRent(), persisted.orientation(),
            persisted.distanceMeters(), persisted.nearbyLandmark(), persisted.districtName(),
            persisted.longitude(), persisted.latitude(), persisted.highlights(),
            persisted.listingStatus(), persisted.dataVersion(), expectedDataVer, toUtc(now));
        if (updated != 1) {
          throw new cc.ivera.alop.framework.common.error.BusinessException(
              cc.ivera.alop.framework.common.error.CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }
      if (outboxHook != null) {
        outboxHook.accept(conn, persisted);
      }
      return persisted;
    });
  }

  public Optional<ListingProfileRecord> markListingOffline(
      long tenantId, long resourceUnitId, Instant now, ListingOutboxHook outboxHook) throws SQLException {
    return inLocalTransaction((conn, mapper) -> {
      ListingProfileRowEntity existing = mapper.findListingProfile(tenantId, resourceUnitId);
      if (existing == null) {
        return Optional.empty();
      }
      long expectedDataVer = existing.getDataVersion() == null ? 0L : existing.getDataVersion();
      int updated = mapper.markListingOffline(tenantId, resourceUnitId, expectedDataVer, toUtc(now));
      if (updated != 1) {
        throw new cc.ivera.alop.framework.common.error.BusinessException(
            cc.ivera.alop.framework.common.error.CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      long nextVersion = expectedDataVer + 1L;
      ListingProfileRecord persisted = new ListingProfileRecord(
          resourceUnitId, tenantId,
          existing.getCityCode(), existing.getCityName(),
          existing.getMonthlyRent(), existing.getOrientation(),
          existing.getDistanceMeters(), existing.getNearbyLandmark(),
          existing.getDistrictName(),
          existing.getLongitude(), existing.getLatitude(),
          existing.getHighlights(), "OFFLINE", nextVersion, existing.getCoverUrl());
      if (outboxHook != null) {
        outboxHook.accept(conn, persisted);
      }
      return Optional.of(persisted);
    });
  }

  public Optional<ResourceUnitRecord> findResourceUnit(long tenantId, long resourceUnitId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      ResourceUnitRowEntity r = session.getMapper(AssetMapper.class).findResourceUnit(tenantId, resourceUnitId);
      if (r == null) {
        return Optional.empty();
      }
      return Optional.of(new ResourceUnitRecord(
          r.getId(), r.getTenantId(), r.getAssetId(),
          r.getSpaceId(), r.getResourceCode(),
          r.getResourceName(), r.getResourceType(),
          r.getArea(), r.getCapacity(),
          Boolean.TRUE.equals(r.getRentable()), Boolean.TRUE.equals(r.getSellable()),
          r.getPhysicalStatus(), r.getSaleStatus(), r.getVersion() == null ? 0 : r.getVersion()));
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
      OfferingRowEntity r = session.getMapper(AssetMapper.class).findOffering(tenantId, offeringId);
      if (r == null) {
        return Optional.empty();
      }
      return Optional.of(new OfferingRecord(
          r.getId(), r.getTenantId(), r.getResourceUnitId(),
          r.getOfferingType(), r.getCurrency(),
          r.getBasePrice(), r.getGuidancePrice(),
          r.getMinimumPrice(),
          toInstant(r.getValidFrom()), toInstant(r.getValidTo()),
          r.getMinimumDurationMinutes(), r.getMaximumDurationMinutes(),
          r.getStatus()));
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
    return inLocalTransaction((conn, mapper) -> {
      ResourceUnitRowEntity r = mapper.findResourceWithAssetForSale(tenantId, resourceUnitId);
      if (r == null) {
        return null;
      }
      long assetId = r.getAssetId();
      boolean sellable = Boolean.TRUE.equals(r.getSellable());
      String assetCode = r.getAssetCode();
      if (!sellable) {
        throw new IllegalStateException("RESOURCE_NOT_SELLABLE");
      }
      if (mapper.markResourceUnitSold(tenantId, resourceUnitId, expectedVersion, toUtc(now)) != 1) {
        throw new IllegalStateException("OPTIMISTIC_LOCK_CONFLICT");
      }
      SoldResourceSnapshot snapshot = new SoldResourceSnapshot(assetId, assetCode, resourceUnitId, expectedVersion + 1);
      if (outboxHook != null) {
        outboxHook.accept(conn, snapshot);
      }
      return snapshot;
    });
  }

  /**
   * Executes {@code markResourceUnitSold} + outbox enqueue on the caller-owned transaction
   * connection (used by {@code SaleTitleTransferredConsumer} so {@code mq_inbox},
   * {@code resource_unit}, and {@code mq_outbox} commit atomically in one TX — P0-11).
   */
  public SoldResourceSnapshot markResourceUnitSoldOnConnection(
      Connection txConn,
      long tenantId,
      long resourceUnitId,
      int expectedVersion,
      Instant now,
      SoldOutboxHook outboxHook) throws SQLException {
    // Do NOT close txSession because DefaultSqlSession.close() closes the caller-owned txConn.
    SqlSession txSession = sqlSessionFactory.openSession(txConn);
    try {
      AssetMapper mapper = txSession.getMapper(AssetMapper.class);
      ResourceUnitRowEntity r = mapper.findResourceWithAssetForSale(tenantId, resourceUnitId);
      if (r == null) {
        return null;
      }
      long assetId = r.getAssetId();
      boolean sellable = Boolean.TRUE.equals(r.getSellable());
      String assetCode = r.getAssetCode();
      if (!sellable) {
        throw new IllegalStateException("RESOURCE_NOT_SELLABLE");
      }
      if (mapper.markResourceUnitSold(tenantId, resourceUnitId, expectedVersion, toUtc(now)) != 1) {
        throw new IllegalStateException("OPTIMISTIC_LOCK_CONFLICT");
      }
      SoldResourceSnapshot snapshot = new SoldResourceSnapshot(assetId, assetCode, resourceUnitId, expectedVersion + 1);
      if (outboxHook != null) {
        outboxHook.accept(txConn, snapshot);
      }
      txSession.flushStatements();
      return snapshot;
    } finally {
      txSession.clearCache();
    }
  }

  /**
   * Atomically schedules a renovation order across the resource's conflict group by bumping
   * every peer's {@code resource_unit.version} in ascending ID order FIRST inside a single local TX
   * before checking overlaps and inserting {@code renovation_order} (P1-20, zero FOR UPDATE).
   */
  public void scheduleRenovationAtomically(
      long id, long tenantId, String renovationNo, long resourceUnitId,
      Instant startTime, Instant endTime, String reason, Instant now) throws SQLException {
    java.util.TreeSet<Long> sortedPeers = new java.util.TreeSet<>(findConflictingResourceIds(tenantId, resourceUnitId));
    sortedPeers.add(resourceUnitId);
    java.util.Map<Long, Integer> expectedVersions = new java.util.LinkedHashMap<>();
    try (SqlSession readSession = sqlSessionFactory.openSession(true)) {
      AssetMapper readMapper = readSession.getMapper(AssetMapper.class);
      for (Long peerId : sortedPeers) {
        ResourceUnitRowEntity peer = readMapper.findResourceUnit(tenantId, peerId);
        if (peer == null) {
          if (peerId == resourceUnitId) {
            throw new cc.ivera.alop.framework.common.error.BusinessException(
                cc.ivera.alop.framework.common.error.CommonErrors.TENANT_ACCESS_DENIED);
          }
          continue;
        }
        expectedVersions.put(peerId, peer.getVersion() == null ? 0 : peer.getVersion());
      }
    }
    LocalDateTime nowUtc = toUtc(now);
    inLocalTransaction((conn, mapper) -> {
      for (java.util.Map.Entry<Long, Integer> entry : expectedVersions.entrySet()) {
        if (mapper.bumpResourceUnitVersionCas(tenantId, entry.getKey(), entry.getValue(), nowUtc) != 1) {
          throw new cc.ivera.alop.framework.common.error.BusinessException(
              cc.ivera.alop.framework.common.error.CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }
      if (mapper.findOverlappingActiveRenovation(
          tenantId, sortedPeers, toUtc(startTime), toUtc(endTime)) != null) {
        throw new cc.ivera.alop.framework.common.error.BusinessException(
            cc.ivera.alop.asset.application.service.AssetHierarchyService.CONFLICT_RENOVATION_OVERLAP);
      }
      mapper.insertRenovationOrder(
          id, tenantId, renovationNo, resourceUnitId, toUtc(startTime), toUtc(endTime), reason);
      return null;
    });
  }

  private static boolean isDuplicateKey(Throwable ex) {
    Throwable cur = ex;
    while (cur != null) {
      if (cur instanceof SQLException sqlEx) {
        String state = sqlEx.getSQLState();
        int code = sqlEx.getErrorCode();
        if ("23000".equals(state) || "23505".equals(state) || code == 1062 || code == 23505) {
          return true;
        }
      }
      String msg = cur.getMessage();
      if (msg != null && (msg.contains("Duplicate entry") || msg.contains("Unique index")
          || msg.contains("UNIQUE constraint") || msg.contains("23505"))) {
        return true;
      }
      cur = cur.getCause();
    }
    return false;
  }

  @FunctionalInterface
  private interface TxWork<T> {
    T run(Connection conn, AssetMapper mapper) throws SQLException;
  }

  private <T> T inLocalTransaction(TxWork<T> work) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      Connection conn = session.getConnection();
      boolean switchedAutoCommit = false;
      boolean committed = false;
      try {
        if (conn.getAutoCommit()) {
          conn.setAutoCommit(false);
          switchedAutoCommit = true;
        }
        T result = work.run(conn, session.getMapper(AssetMapper.class));
        if (switchedAutoCommit) {
          conn.commit();
        } else {
          session.commit();
        }
        committed = true;
        return result;
      } finally {
        if (!committed) {
          try {
            if (switchedAutoCommit) {
              conn.rollback();
            } else {
              session.rollback();
            }
          } catch (SQLException ignored) {
          }
        }
        if (switchedAutoCommit) {
          try {
            conn.setAutoCommit(true);
          } catch (SQLException ignored) {
          }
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

  private static Instant toInstant(LocalDateTime ldt) {
    return ldt == null ? null : ldt.toInstant(ZoneOffset.UTC);
  }
}
