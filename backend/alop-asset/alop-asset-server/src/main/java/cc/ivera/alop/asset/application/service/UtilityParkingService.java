package cc.ivera.alop.asset.application.service;

import cc.ivera.alop.asset.infrastructure.persistence.entity.ParkingProfileRowEntity;
import cc.ivera.alop.asset.infrastructure.persistence.entity.UtilityMeterReadingRowEntity;
import cc.ivera.alop.asset.infrastructure.persistence.entity.UtilityMeterRowEntity;
import cc.ivera.alop.asset.infrastructure.persistence.mapper.AssetMapper;
import cc.ivera.alop.asset.domain.meter.MeterReading;
import cc.ivera.alop.asset.domain.model.ScheduleInterval;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free, optimistic-CAS service for utility meters, meter bindings, readings,
 * reading verification/correction, and parking profiles (utility-parking.yaml).
 */
public class UtilityParkingService {

  public static final ErrorDefinition UTILITY_NOT_FOUND =
      new ErrorDefinition("UTILITY_RESOURCE_NOT_FOUND", 404, false, "Utility or parking resource not found");

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(17);

  public UtilityParkingService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC());
  }

  public UtilityParkingService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(
        MybatisSqlSessionFactoryHelper.build(
            Objects.requireNonNull(dataSource, "dataSource must not be null"),
            List.of(AssetMapper.class),
            List.of("mapper/AssetMapper.xml")),
        idGenerator,
        clock);
  }

  public UtilityParkingService(SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public record MeterView(
      long id, long tenantId, String meterNo, String utilityType, String unitCode,
      String meterScope, String readingMode, BigDecimal multiplier, String serialNo,
      String status, int version) {}

  public record MeterBindingView(
      long id, long tenantId, long meterId, Long assetId, Long spaceId, Long resourceUnitId,
      String allocationMethod, BigDecimal allocationRatio, Instant effectiveFrom,
      Instant effectiveTo, String status, int version) {}

  public record MeterReadingView(
      long id, long tenantId, long meterId, String readingNo, Instant periodStart, Instant periodEnd,
      BigDecimal previousReading, BigDecimal currentReading, BigDecimal consumption,
      String sourceType, int versionNo, Long supersedesReadingId, String status) {}

  public record ParkingProfileView(
      long id, long tenantId, long resourceUnitId, String parkingNo, String zone, String floorNo,
      String parkingType, boolean indoor, boolean chargingSupported, Long chargerMeterId,
      String vehicleSizeLimit, String status, int version) {}

  public MeterView registerMeter(
      long tenantId, String meterNo, String utilityType, String unitCode, String meterScope,
      String readingMode, BigDecimal multiplier, String serialNo) throws SQLException {
    if (meterNo == null || meterNo.isBlank() || utilityType == null || unitCode == null
        || meterScope == null || readingMode == null) {
      throw new IllegalArgumentException("Missing required meter fields");
    }
    long id = idGenerator.getAsLong();
    LocalDateTime now = toUtc(clock.instant());
    BigDecimal mult = multiplier != null ? multiplier : BigDecimal.ONE;
    String normNo = meterNo.trim();
    String normType = utilityType.trim().toUpperCase();
    String normUnit = unitCode.trim().toUpperCase();
    String normScope = meterScope.trim().toUpperCase();
    String normMode = readingMode.trim().toUpperCase();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(AssetMapper.class).insertMeter(
          id, tenantId, normNo, normType, normUnit, normScope, normMode, mult, serialNo, now);
    }
    return new MeterView(id, tenantId, normNo, normType, normUnit, normScope, normMode, mult, serialNo, "ACTIVE", 0);
  }

  public MeterBindingView bindMeter(
      long tenantId, long meterId, Long assetId, Long spaceId, Long resourceUnitId,
      String allocationMethod, BigDecimal allocationRatio, Instant effectiveFrom, Instant effectiveTo)
      throws SQLException {
    if (allocationMethod == null || allocationMethod.isBlank()) {
      throw new IllegalArgumentException("allocationMethod is required");
    }
    Instant now = clock.instant();
    Instant effFrom = effectiveFrom != null ? effectiveFrom : now;
    long id = idGenerator.getAsLong();
    String normMethod = allocationMethod.trim().toUpperCase();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(AssetMapper.class).insertMeterBinding(
          id, tenantId, meterId, assetId, spaceId, resourceUnitId, normMethod, allocationRatio,
          toUtc(effFrom), effectiveTo == null ? null : toUtc(effectiveTo), toUtc(now));
    }
    return new MeterBindingView(
        id, tenantId, meterId, assetId, spaceId, resourceUnitId,
        normMethod, allocationRatio, effFrom, effectiveTo, "ACTIVE", 0);
  }

  public MeterReadingView submitReading(
      long tenantId, long meterId, Instant periodStart, Instant periodEnd,
      BigDecimal previousReading, BigDecimal currentReading, String sourceType,
      Long evidenceFileId, Long handoverOrderId, long operatorId) throws SQLException {
    if (periodStart == null || periodEnd == null || previousReading == null || currentReading == null
        || currentReading.compareTo(previousReading) < 0 || sourceType == null) {
      throw new IllegalArgumentException("Invalid meter reading submission");
    }
    ScheduleInterval period = new ScheduleInterval(periodStart, periodEnd);
    LocalDateTime now = toUtc(clock.instant());
    long id = idGenerator.getAsLong();
    String readingNo = "MR-" + id;
    String normSource = sourceType.trim().toUpperCase();
    BigDecimal consumption;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      AssetMapper mapper = session.getMapper(AssetMapper.class);
      UtilityMeterRowEntity meter = mapper.findMeter(tenantId, meterId);
      if (meter == null) throw new BusinessException(UTILITY_NOT_FOUND);
      BigDecimal multiplier = meter.getMultiplier();
      MeterReading reading = MeterReading.draft(id, tenantId, meterId, period,
          previousReading, currentReading, multiplier, 1, null);
      reading.submit();
      consumption = reading.consumption();
      mapper.insertMeterReading(
          id, tenantId, meterId, readingNo, toUtc(period.start()), toUtc(period.end()),
          previousReading, currentReading, consumption, normSource, 1, null,
          handoverOrderId, evidenceFileId, operatorId, now);
    }
    return new MeterReadingView(
        id, tenantId, meterId, readingNo, periodStart, periodEnd,
        previousReading, currentReading, consumption, normSource, 1, null, "SUBMITTED");
  }

  public MeterReadingView verifyReading(long tenantId, long readingId, long operatorId) throws SQLException {
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      AssetMapper mapper = session.getMapper(AssetMapper.class);
      MeterReadingView existing = queryReading(mapper, tenantId, readingId);
      if ("VERIFIED".equals(existing.status())) {
        return existing;
      }
      if (mapper.verifyMeterReading(tenantId, readingId, operatorId, now) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return queryReading(mapper, tenantId, readingId);
    }
  }

  public MeterReadingView correctReading(
      long tenantId, long readingId, BigDecimal previousReading, BigDecimal currentReading,
      Long evidenceFileId, long operatorId) throws SQLException {
    if (previousReading == null || currentReading == null || currentReading.compareTo(previousReading) < 0) {
      throw new IllegalArgumentException("Invalid corrected reading range");
    }
    LocalDateTime now = toUtc(clock.instant());
    long newId = idGenerator.getAsLong();
    String newNo = "MR-" + newId;
    BigDecimal consumption = currentReading.subtract(previousReading);
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        AssetMapper mapper = session.getMapper(AssetMapper.class);
        MeterReadingView orig = queryReading(mapper, tenantId, readingId);
        if (mapper.supersedeMeterReading(tenantId, readingId, now) != 1) {
          session.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        int nextVer = orig.versionNo() + 1;
        UtilityMeterRowEntity meter = mapper.findMeter(tenantId, orig.meterId());
        if (meter == null) {
          session.rollback();
          throw new BusinessException(UTILITY_NOT_FOUND);
        }
        MeterReading corrected = MeterReading.draft(
            newId, tenantId, orig.meterId(), new ScheduleInterval(orig.periodStart(), orig.periodEnd()),
            previousReading, currentReading, meter.getMultiplier(), nextVer, readingId);
        mapper.insertMeterReading(
            newId, tenantId, orig.meterId(), newNo, toUtc(orig.periodStart()), toUtc(orig.periodEnd()),
            previousReading, currentReading, corrected.consumption(), orig.sourceType(), nextVer,
            readingId, null, evidenceFileId, operatorId, now);
        MeterReadingView created = queryReading(mapper, tenantId, newId);
        session.commit();
        committed = true;
        return created;
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  public ParkingProfileView upsertParkingProfile(
      long tenantId, long resourceUnitId, String parkingNo, String zone, String floorNo,
      String parkingType, boolean indoor, boolean chargingSupported, Long chargerMeterId,
      String vehicleSizeLimit) throws SQLException {
    if (parkingNo == null || parkingNo.isBlank() || parkingType == null || parkingType.isBlank()) {
      throw new IllegalArgumentException("parkingNo and parkingType are required");
    }
    LocalDateTime now = toUtc(clock.instant());
    String normNo = parkingNo.trim();
    String normType = parkingType.trim().toUpperCase();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      AssetMapper mapper = session.getMapper(AssetMapper.class);
      ParkingProfileRowEntity existing = mapper.findParkingProfile(tenantId, resourceUnitId);
      if (existing == null) {
        long id = idGenerator.getAsLong();
        try {
          mapper.insertParkingProfile(
              id, tenantId, resourceUnitId, normNo, zone, floorNo, normType,
              indoor ? 1 : 0, chargingSupported ? 1 : 0, chargerMeterId, vehicleSizeLimit, now);
          return new ParkingProfileView(
              id, tenantId, resourceUnitId, normNo, zone, floorNo, normType,
              indoor, chargingSupported, chargerMeterId, vehicleSizeLimit, "ACTIVE", 0);
        } catch (RuntimeException dupEx) {
          if (isDuplicateKey(dupEx)) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
          throw dupEx;
        }
      }
      long existingId = existing.getId();
      int existingVer = existing.getVersion() == null ? 0 : existing.getVersion();
      if (mapper.updateParkingProfile(
          tenantId, existingId, existingVer, normNo, zone, floorNo, normType,
          indoor ? 1 : 0, chargingSupported ? 1 : 0, chargerMeterId, vehicleSizeLimit, now) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return new ParkingProfileView(
          existingId, tenantId, resourceUnitId, normNo, zone, floorNo, normType,
          indoor, chargingSupported, chargerMeterId, vehicleSizeLimit, "ACTIVE", existingVer + 1);
    }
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

  private static MeterReadingView queryReading(AssetMapper mapper, long tenantId, long readingId) {
    UtilityMeterReadingRowEntity r = mapper.findMeterReading(tenantId, readingId);
    if (r == null) {
      throw new BusinessException(UTILITY_NOT_FOUND);
    }
    return new MeterReadingView(
        r.getId(), r.getTenantId(), r.getMeterId(),
        r.getReadingNo(), toInstant(r.getPeriodStart()),
        toInstant(r.getPeriodEnd()), r.getPreviousReading(),
        r.getCurrentReading(), r.getConsumption(),
        r.getSourceType(), r.getVersionNo() == null ? 0 : r.getVersionNo(),
        r.getSupersedesReadingId(), r.getStatus());
  }

  private static LocalDateTime toUtc(Instant instant) {
    return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static Instant toInstant(LocalDateTime ldt) {
    return ldt == null ? null : ldt.toInstant(ZoneOffset.UTC);
  }
}
