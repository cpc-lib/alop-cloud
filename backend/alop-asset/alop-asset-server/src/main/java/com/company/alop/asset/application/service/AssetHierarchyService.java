package com.company.alop.asset.application.service;

import com.company.alop.asset.infrastructure.persistence.repository.JdbcAssetRepository;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import java.util.function.LongSupplier;

/**
 * Application service for Asset -> Space -> ResourceUnit hierarchy, conflict groups,
 * optimistic-CAS asset submission, and availability checks.
 */
public class AssetHierarchyService {

  private final JdbcAssetRepository repository;
  private final LongSupplier idGenerator;
  private final Clock clock;

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(16);

  public AssetHierarchyService(JdbcAssetRepository repository) {
    this(repository, DEFAULT_IDS::nextId, Clock.systemUTC());
  }

  public AssetHierarchyService(JdbcAssetRepository repository, LongSupplier idGenerator, Clock clock) {
    this.repository = Objects.requireNonNull(repository, "repository must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public record AvailabilityResult(boolean available, String reason, Set<Long> checkedResourceIds) {
  }

  public JdbcAssetRepository.AssetRecord createAsset(
      long tenantId, long actorUserId, String assetCode, String assetName,
      String assetType, String ownershipType, String operationMode, Long managementTeamId) throws SQLException {
    long id = idGenerator.getAsLong();
    JdbcAssetRepository.AssetRecord record = new JdbcAssetRepository.AssetRecord(
        id, tenantId, assetCode.trim(), assetName.trim(), assetType.trim(),
        ownershipType.trim(), operationMode.trim(), "DRAFT", managementTeamId, 0);
    repository.insertAsset(record, actorUserId, clock.instant());
    return record;
  }

  public void submitAsset(long tenantId, long assetId, int expectedVersion, long actorUserId) throws SQLException {
    boolean updated = repository.compareAndSubmitAsset(tenantId, assetId, expectedVersion, actorUserId, clock.instant());
    if (!updated) {
      throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
    }
  }

  public JdbcAssetRepository.SpaceRecord createSpace(
      long tenantId, long assetId, Long parentSpaceId, String spaceCode, String spaceName, String spaceType)
      throws SQLException {
    repository.findAsset(tenantId, assetId)
        .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));
    int levelNo = 1;
    if (parentSpaceId != null) {
      JdbcAssetRepository.SpaceRecord parent = repository.findSpace(tenantId, parentSpaceId)
          .filter(s -> s.assetId() == assetId)
          .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));
      levelNo = parent.levelNo() + 1;
    }
    JdbcAssetRepository.SpaceRecord space = new JdbcAssetRepository.SpaceRecord(
        idGenerator.getAsLong(), tenantId, assetId, parentSpaceId,
        spaceCode.trim(), spaceName.trim(), spaceType.trim(), levelNo, "ACTIVE");
    repository.insertSpace(space, clock.instant());
    return space;
  }

  public JdbcAssetRepository.ResourceUnitRecord createResourceUnit(
      long tenantId, long assetId, Long spaceId, String resourceCode, String resourceName,
      String resourceType, BigDecimal area, Integer capacity, boolean rentable, boolean sellable) throws SQLException {
    repository.findAsset(tenantId, assetId)
        .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));
    if (spaceId != null) {
      repository.findSpace(tenantId, spaceId)
          .filter(s -> s.assetId() == assetId)
          .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));
    }
    JdbcAssetRepository.ResourceUnitRecord unit = new JdbcAssetRepository.ResourceUnitRecord(
        idGenerator.getAsLong(), tenantId, assetId, spaceId, resourceCode.trim(), resourceName.trim(),
        resourceType.trim(), area, capacity, rentable, sellable, "AVAILABLE", "ON_SHELF", 0);
    repository.insertResourceUnit(unit, clock.instant());
    return unit;
  }

  public long createConflictGroup(long tenantId, String groupCode, String groupType, String name) throws SQLException {
    long id = idGenerator.getAsLong();
    repository.insertConflictGroup(id, tenantId, groupCode.trim(), groupType.trim(), name.trim());
    return id;
  }

  public void addConflictGroupMember(long tenantId, long groupId, long resourceUnitId) throws SQLException {
    repository.findResourceUnit(tenantId, resourceUnitId)
        .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));
    repository.addConflictGroupMember(tenantId, groupId, resourceUnitId);
  }

  public long scheduleRenovation(
      long tenantId, String renovationNo, long resourceUnitId,
      Instant startTime, Instant endTime, String reason) throws SQLException {
    if (startTime == null || endTime == null || !endTime.isAfter(startTime)) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    repository.findResourceUnit(tenantId, resourceUnitId)
        .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));
    long id = idGenerator.getAsLong();
    repository.insertRenovationOrder(id, tenantId, renovationNo.trim(), resourceUnitId, startTime, endTime, reason);
    return id;
  }

  public AvailabilityResult checkAvailability(long tenantId, long resourceUnitId, Instant startTime, Instant endTime)
      throws SQLException {
    if (startTime == null || endTime == null || !endTime.isAfter(startTime)) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    JdbcAssetRepository.ResourceUnitRecord unit = repository.findResourceUnit(tenantId, resourceUnitId)
        .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));
    if (!unit.rentable() || !"AVAILABLE".equals(unit.physicalStatus())) {
      return new AvailabilityResult(false, "RESOURCE_NOT_AVAILABLE", Set.of(resourceUnitId));
    }
    Set<Long> conflictScope = repository.findConflictingResourceIds(tenantId, resourceUnitId);
    if (repository.hasOverlappingActiveRenovation(tenantId, conflictScope, startTime, endTime)) {
      return new AvailabilityResult(false, "CONFLICT_RENOVATION_OVERLAP", conflictScope);
    }
    return new AvailabilityResult(true, "AVAILABLE", conflictScope);
  }
}
