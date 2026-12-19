package com.company.alop.asset.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Lock-free, optimistic-CAS service for utility meters, meter bindings, readings,
 * reading verification/correction, and parking profiles (utility-parking.yaml).
 */
public class UtilityParkingService {

  public static final ErrorDefinition UTILITY_NOT_FOUND =
      new ErrorDefinition("UTILITY_RESOURCE_NOT_FOUND", 404, false, "Utility or parking resource not found");

  private final DataSource dataSource;
  private final LongSupplier idGenerator;
  private final Clock clock;

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(17);

  public UtilityParkingService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC());
  }

  public UtilityParkingService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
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
    Instant now = clock.instant();
    BigDecimal mult = multiplier != null ? multiplier : BigDecimal.ONE;
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO utility_meter (id, tenant_id, meter_no, utility_type, unit_code, meter_scope, "
                 + "reading_mode, multiplier, serial_no, status, created_at, updated_at, version) "
                 + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?, ?, 0)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, meterNo.trim());
      ps.setString(4, utilityType.trim().toUpperCase());
      ps.setString(5, unitCode.trim().toUpperCase());
      ps.setString(6, meterScope.trim().toUpperCase());
      ps.setString(7, readingMode.trim().toUpperCase());
      ps.setBigDecimal(8, mult);
      ps.setString(9, serialNo);
      ps.setTimestamp(10, Timestamp.from(now));
      ps.setTimestamp(11, Timestamp.from(now));
      ps.executeUpdate();
    }
    return new MeterView(
        id, tenantId, meterNo.trim(), utilityType.trim().toUpperCase(),
        unitCode.trim().toUpperCase(), meterScope.trim().toUpperCase(),
        readingMode.trim().toUpperCase(), mult, serialNo, "ACTIVE", 0);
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
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO utility_meter_binding (id, tenant_id, meter_id, asset_id, space_id, resource_unit_id, "
                 + "allocation_method, allocation_ratio, effective_from, effective_to, status, "
                 + "created_at, updated_at, version) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?, ?, 0)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setLong(3, meterId);
      if (assetId == null) ps.setNull(4, Types.BIGINT); else ps.setLong(4, assetId);
      if (spaceId == null) ps.setNull(5, Types.BIGINT); else ps.setLong(5, spaceId);
      if (resourceUnitId == null) ps.setNull(6, Types.BIGINT); else ps.setLong(6, resourceUnitId);
      ps.setString(7, allocationMethod.trim().toUpperCase());
      if (allocationRatio == null) ps.setNull(8, Types.DECIMAL); else ps.setBigDecimal(8, allocationRatio);
      ps.setTimestamp(9, Timestamp.from(effFrom));
      ps.setTimestamp(10, effectiveTo == null ? null : Timestamp.from(effectiveTo));
      ps.setTimestamp(11, Timestamp.from(now));
      ps.setTimestamp(12, Timestamp.from(now));
      ps.executeUpdate();
    }
    return new MeterBindingView(
        id, tenantId, meterId, assetId, spaceId, resourceUnitId,
        allocationMethod.trim().toUpperCase(), allocationRatio, effFrom, effectiveTo, "ACTIVE", 0);
  }

  public MeterReadingView submitReading(
      long tenantId, long meterId, Instant periodStart, Instant periodEnd,
      BigDecimal previousReading, BigDecimal currentReading, String sourceType,
      Long evidenceFileId, Long handoverOrderId, long operatorId) throws SQLException {
    if (periodStart == null || periodEnd == null || previousReading == null || currentReading == null
        || currentReading.compareTo(previousReading) < 0 || sourceType == null) {
      throw new IllegalArgumentException("Invalid meter reading submission");
    }
    Instant now = clock.instant();
    long id = idGenerator.getAsLong();
    String readingNo = "MR-" + id;
    BigDecimal consumption = currentReading.subtract(previousReading);
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO utility_meter_reading (id, tenant_id, meter_id, reading_no, period_start, period_end, "
                 + "previous_reading, current_reading, consumption, source_type, version_no, "
                 + "handover_order_id, evidence_file_id, status, submitted_by, submitted_at, created_at, updated_at) "
                 + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?, 'SUBMITTED', ?, ?, ?, ?)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setLong(3, meterId);
      ps.setString(4, readingNo);
      ps.setTimestamp(5, Timestamp.from(periodStart));
      ps.setTimestamp(6, Timestamp.from(periodEnd));
      ps.setBigDecimal(7, previousReading);
      ps.setBigDecimal(8, currentReading);
      ps.setBigDecimal(9, consumption);
      ps.setString(10, sourceType.trim().toUpperCase());
      if (handoverOrderId == null) ps.setNull(11, Types.BIGINT); else ps.setLong(11, handoverOrderId);
      if (evidenceFileId == null) ps.setNull(12, Types.BIGINT); else ps.setLong(12, evidenceFileId);
      ps.setLong(13, operatorId);
      ps.setTimestamp(14, Timestamp.from(now));
      ps.setTimestamp(15, Timestamp.from(now));
      ps.setTimestamp(16, Timestamp.from(now));
      ps.executeUpdate();
    }
    return new MeterReadingView(
        id, tenantId, meterId, readingNo, periodStart, periodEnd,
        previousReading, currentReading, consumption, sourceType.trim().toUpperCase(),
        1, null, "SUBMITTED");
  }

  public MeterReadingView verifyReading(long tenantId, long readingId, long operatorId) throws SQLException {
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      MeterReadingView existing = queryReading(conn, tenantId, readingId);
      if ("VERIFIED".equals(existing.status())) {
        return existing;
      }
      try (PreparedStatement upd = conn.prepareStatement(
          "UPDATE utility_meter_reading SET status = 'VERIFIED', verified_by = ?, verified_at = ?, updated_at = ? "
              + "WHERE tenant_id = ? AND id = ? AND status = 'SUBMITTED'")) {
        upd.setLong(1, operatorId);
        upd.setTimestamp(2, Timestamp.from(now));
        upd.setTimestamp(3, Timestamp.from(now));
        upd.setLong(4, tenantId);
        upd.setLong(5, readingId);
        if (upd.executeUpdate() != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }
      return queryReading(conn, tenantId, readingId);
    }
  }

  public MeterReadingView correctReading(
      long tenantId, long readingId, BigDecimal previousReading, BigDecimal currentReading,
      Long evidenceFileId, long operatorId) throws SQLException {
    if (previousReading == null || currentReading == null || currentReading.compareTo(previousReading) < 0) {
      throw new IllegalArgumentException("Invalid corrected reading range");
    }
    Instant now = clock.instant();
    long newId = idGenerator.getAsLong();
    String newNo = "MR-" + newId;
    BigDecimal consumption = currentReading.subtract(previousReading);
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      try {
        MeterReadingView orig = queryReading(conn, tenantId, readingId);
        try (PreparedStatement upd = conn.prepareStatement(
            "UPDATE utility_meter_reading SET status = 'SUPERSEDED', updated_at = ? "
                + "WHERE tenant_id = ? AND id = ? AND status IN ('SUBMITTED', 'VERIFIED')")) {
          upd.setTimestamp(1, Timestamp.from(now));
          upd.setLong(2, tenantId);
          upd.setLong(3, readingId);
          if (upd.executeUpdate() != 1) {
            conn.rollback();
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
        }
        int nextVer = orig.versionNo() + 1;
        try (PreparedStatement ins = conn.prepareStatement(
            "INSERT INTO utility_meter_reading (id, tenant_id, meter_id, reading_no, period_start, period_end, "
                + "previous_reading, current_reading, consumption, source_type, version_no, "
                + "supersedes_reading_id, evidence_file_id, status, submitted_by, submitted_at, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'SUBMITTED', ?, ?, ?, ?)")) {
          ins.setLong(1, newId);
          ins.setLong(2, tenantId);
          ins.setLong(3, orig.meterId());
          ins.setString(4, newNo);
          ins.setTimestamp(5, Timestamp.from(orig.periodStart()));
          ins.setTimestamp(6, Timestamp.from(orig.periodEnd()));
          ins.setBigDecimal(7, previousReading);
          ins.setBigDecimal(8, currentReading);
          ins.setBigDecimal(9, consumption);
          ins.setString(10, orig.sourceType());
          ins.setInt(11, nextVer);
          ins.setLong(12, readingId);
          if (evidenceFileId == null) ins.setNull(13, Types.BIGINT); else ins.setLong(13, evidenceFileId);
          ins.setLong(14, operatorId);
          ins.setTimestamp(15, Timestamp.from(now));
          ins.setTimestamp(16, Timestamp.from(now));
          ins.setTimestamp(17, Timestamp.from(now));
          ins.executeUpdate();
        }
        conn.commit();
        committed = true;
        return queryReading(conn, tenantId, newId);
      } catch (SQLException | RuntimeException | Error ex) {
        try { conn.rollback(); } catch (SQLException ignored) {}
        throw ex;
      } finally {
        if (committed) conn.setAutoCommit(prev);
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
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      Long existingId = null;
      Integer existingVer = null;
      try (PreparedStatement sel = conn.prepareStatement(
          "SELECT id, version FROM parking_space_profile WHERE tenant_id = ? AND resource_unit_id = ?")) {
        sel.setLong(1, tenantId);
        sel.setLong(2, resourceUnitId);
        try (ResultSet rs = sel.executeQuery()) {
          if (rs.next()) {
            existingId = rs.getLong("id");
            existingVer = rs.getInt("version");
          }
        }
      }
      if (existingId == null) {
        long id = idGenerator.getAsLong();
        try (PreparedStatement ins = conn.prepareStatement(
            "INSERT INTO parking_space_profile (id, tenant_id, resource_unit_id, parking_no, zone, floor_no, "
                + "parking_type, indoor, charging_supported, charger_meter_id, vehicle_size_limit, status, "
                + "created_at, updated_at, version) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?, ?, 0)")) {
          ins.setLong(1, id);
          ins.setLong(2, tenantId);
          ins.setLong(3, resourceUnitId);
          ins.setString(4, parkingNo.trim());
          ins.setString(5, zone);
          ins.setString(6, floorNo);
          ins.setString(7, parkingType.trim().toUpperCase());
          ins.setInt(8, indoor ? 1 : 0);
          ins.setInt(9, chargingSupported ? 1 : 0);
          if (chargerMeterId == null) ins.setNull(10, Types.BIGINT); else ins.setLong(10, chargerMeterId);
          ins.setString(11, vehicleSizeLimit);
          ins.setTimestamp(12, Timestamp.from(now));
          ins.setTimestamp(13, Timestamp.from(now));
          ins.executeUpdate();
        }
        return new ParkingProfileView(
            id, tenantId, resourceUnitId, parkingNo.trim(), zone, floorNo,
            parkingType.trim().toUpperCase(), indoor, chargingSupported, chargerMeterId,
            vehicleSizeLimit, "ACTIVE", 0);
      } else {
        try (PreparedStatement upd = conn.prepareStatement(
            "UPDATE parking_space_profile SET parking_no = ?, zone = ?, floor_no = ?, parking_type = ?, "
                + "indoor = ?, charging_supported = ?, charger_meter_id = ?, vehicle_size_limit = ?, "
                + "updated_at = ?, version = version + 1 "
                + "WHERE tenant_id = ? AND id = ? AND version = ?")) {
          upd.setString(1, parkingNo.trim());
          upd.setString(2, zone);
          upd.setString(3, floorNo);
          upd.setString(4, parkingType.trim().toUpperCase());
          upd.setInt(5, indoor ? 1 : 0);
          upd.setInt(6, chargingSupported ? 1 : 0);
          if (chargerMeterId == null) upd.setNull(7, Types.BIGINT); else upd.setLong(7, chargerMeterId);
          upd.setString(8, vehicleSizeLimit);
          upd.setTimestamp(9, Timestamp.from(now));
          upd.setLong(10, tenantId);
          upd.setLong(11, existingId);
          upd.setInt(12, existingVer);
          if (upd.executeUpdate() != 1) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
        }
        return new ParkingProfileView(
            existingId, tenantId, resourceUnitId, parkingNo.trim(), zone, floorNo,
            parkingType.trim().toUpperCase(), indoor, chargingSupported, chargerMeterId,
            vehicleSizeLimit, "ACTIVE", existingVer + 1);
      }
    }
  }

  private static MeterReadingView queryReading(Connection conn, long tenantId, long readingId) throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement(
        "SELECT id, tenant_id, meter_id, reading_no, period_start, period_end, previous_reading, "
            + "current_reading, consumption, source_type, version_no, supersedes_reading_id, status "
            + "FROM utility_meter_reading WHERE tenant_id = ? AND id = ?")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, readingId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) throw new BusinessException(UTILITY_NOT_FOUND);
        long sup = rs.getLong("supersedes_reading_id");
        Long supId = rs.wasNull() ? null : sup;
        return new MeterReadingView(
            rs.getLong("id"), rs.getLong("tenant_id"), rs.getLong("meter_id"),
            rs.getString("reading_no"), rs.getTimestamp("period_start").toInstant(),
            rs.getTimestamp("period_end").toInstant(), rs.getBigDecimal("previous_reading"),
            rs.getBigDecimal("current_reading"), rs.getBigDecimal("consumption"),
            rs.getString("source_type"), rs.getInt("version_no"), supId, rs.getString("status"));
      }
    }
  }
}
