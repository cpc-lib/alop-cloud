package com.company.alop.reservation.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Lock-free optimistic-CAS reservation service enforcing INV-RES-001 (no time overlap across
 * target resources and conflict-group peers) via resource_schedule_guard CAS + resource_occupancy.
 * Never uses SELECT ... FOR UPDATE.
 */
public class ReservationService {

  private final DataSource dataSource;
  private final LongSupplier idGenerator;
  private final Clock clock;

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(33);

  public ReservationService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC());
  }

  public ReservationService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public record ReservationItemCmd(
      long resourceUnitId,
      long offeringId,
      Instant startTime,
      Instant endTime,
      BigDecimal quotedPrice,
      Set<Long> conflictPeerResourceIds
  ) {
  }

  public record ReservationResult(long reservationId, String reservationNo, String status) {
  }

  public record ReservationSummary(
      long reservationId,
      String reservationNo,
      long customerId,
      long quotationVersionId,
      Instant holdExpireAt,
      String status,
      Long convertedAgreementId,
      int version,
      Instant createdAt,
      Instant updatedAt
  ) {
  }

  public record ReservationItemDetail(
      long itemId,
      long resourceUnitId,
      long offeringId,
      Instant startTime,
      Instant endTime,
      BigDecimal quotedPrice
  ) {
  }

  public record ReservationDetail(ReservationSummary reservation, List<ReservationItemDetail> items) {
  }

  public record ReservationPage(List<ReservationSummary> items, long total, int pageNo, int pageSize) {
  }

  public static final ErrorDefinition RESERVATION_NOT_FOUND =
      new ErrorDefinition("RESERVATION_NOT_FOUND", 404, false, "Reservation not found");

  public ReservationResult createReservation(
      long tenantId,
      String reservationNo,
      long customerId,
      long quotationVersionId,
      Instant holdExpireAt,
      List<ReservationItemCmd> items) throws SQLException {
    if (tenantId <= 0 || reservationNo == null || reservationNo.isBlank()
        || items == null || items.isEmpty() || holdExpireAt == null) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    // Canonical sorted set of all resource IDs (targets + conflict-group peers) to guard via optimistic CAS.
    TreeSet<Long> guardedResourceIds = new TreeSet<>();
    for (ReservationItemCmd item : items) {
      if (item.startTime() == null || item.endTime() == null || !item.endTime().isAfter(item.startTime())) {
        throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
      }
      guardedResourceIds.add(item.resourceUnitId());
      if (item.conflictPeerResourceIds() != null) {
        guardedResourceIds.addAll(item.conflictPeerResourceIds());
      }
    }

    Instant now = clock.instant();
    // Phase 1 (outside write tx): read current schedule_version for every guarded resource.
    Map<Long, Long> expectedVersions = readOrInitGuardVersions(tenantId, guardedResourceIds, now);

    // Phase 2 (short local JDBC write tx): optimistic CAS bump on resource_schedule_guard,
    // verify zero overlapping occupancy, and insert reservation + items + HELD occupancy atomically.
    long reservationId = idGenerator.getAsLong();
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      try {
        for (Map.Entry<Long, Long> entry : expectedVersions.entrySet()) {
          int updated;
          try (PreparedStatement ps = conn.prepareStatement(
              "UPDATE resource_schedule_guard SET schedule_version = schedule_version + 1, updated_at = ? "
                  + "WHERE tenant_id = ? AND resource_unit_id = ? AND schedule_version = ?")) {
            ps.setTimestamp(1, Timestamp.from(now));
            ps.setLong(2, tenantId);
            ps.setLong(3, entry.getKey());
            ps.setLong(4, entry.getValue());
            updated = ps.executeUpdate();
          }
          if (updated != 1) {
            conn.rollback();
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
        }

        for (ReservationItemCmd item : items) {
          TreeSet<Long> checkIds = new TreeSet<>();
          checkIds.add(item.resourceUnitId());
          if (item.conflictPeerResourceIds() != null) {
            checkIds.addAll(item.conflictPeerResourceIds());
          }
          if (hasOverlappingOccupancy(conn, tenantId, checkIds, item.startTime(), item.endTime())) {
            conn.rollback();
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
        }

        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO reservation (id, tenant_id, reservation_no, customer_id, quotation_version_id, "
                + "hold_expire_at, deposit_required, deposit_amount, deposit_paid_amount, status, version, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, 0, 0, 0, 'HELD', 0, ?, ?)")) {
          ps.setLong(1, reservationId);
          ps.setLong(2, tenantId);
          ps.setString(3, reservationNo.trim());
          ps.setLong(4, customerId);
          ps.setLong(5, quotationVersionId);
          ps.setTimestamp(6, Timestamp.from(holdExpireAt));
          ps.setTimestamp(7, Timestamp.from(now));
          ps.setTimestamp(8, Timestamp.from(now));
          ps.executeUpdate();
        }

        for (ReservationItemCmd item : items) {
          try (PreparedStatement ps = conn.prepareStatement(
              "INSERT INTO reservation_item (id, tenant_id, reservation_id, resource_unit_id, offering_id, "
                  + "start_time, end_time, quoted_price) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setLong(1, idGenerator.getAsLong());
            ps.setLong(2, tenantId);
            ps.setLong(3, reservationId);
            ps.setLong(4, item.resourceUnitId());
            ps.setLong(5, item.offeringId());
            ps.setTimestamp(6, Timestamp.from(item.startTime()));
            ps.setTimestamp(7, Timestamp.from(item.endTime()));
            ps.setBigDecimal(8, item.quotedPrice() != null ? item.quotedPrice() : BigDecimal.ZERO);
            ps.executeUpdate();
          }
          try (PreparedStatement ps = conn.prepareStatement(
              "INSERT INTO resource_occupancy (id, tenant_id, resource_unit_id, occupancy_type, "
                  + "start_time, end_time, source_type, source_id, status, version) "
                  + "VALUES (?, ?, ?, 'RESERVATION_HOLD', ?, ?, 'RESERVATION', ?, 'HELD', 0)")) {
            ps.setLong(1, idGenerator.getAsLong());
            ps.setLong(2, tenantId);
            ps.setLong(3, item.resourceUnitId());
            ps.setTimestamp(4, Timestamp.from(item.startTime()));
            ps.setTimestamp(5, Timestamp.from(item.endTime()));
            ps.setLong(6, reservationId);
            ps.executeUpdate();
          }
        }

        conn.commit();
        committed = true;
        return new ReservationResult(reservationId, reservationNo.trim(), "HELD");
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

  public void cancelReservation(long tenantId, long reservationId, int expectedVersion) throws SQLException {
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      try {
        int updated;
        try (PreparedStatement ps = conn.prepareStatement(
            "UPDATE reservation SET status = 'CANCELLED', version = version + 1, updated_at = ? "
                + "WHERE tenant_id = ? AND id = ? AND status = 'HELD' AND version = ?")) {
          ps.setTimestamp(1, Timestamp.from(now));
          ps.setLong(2, tenantId);
          ps.setLong(3, reservationId);
          ps.setInt(4, expectedVersion);
          updated = ps.executeUpdate();
        }
        if (updated != 1) {
          conn.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        try (PreparedStatement ps = conn.prepareStatement(
            "UPDATE resource_occupancy SET status = 'RELEASED', version = version + 1 "
                + "WHERE tenant_id = ? AND source_type = 'RESERVATION' AND source_id = ? AND status = 'HELD'")) {
          ps.setLong(1, tenantId);
          ps.setLong(2, reservationId);
          ps.executeUpdate();
        }
        conn.commit();
        committed = true;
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

  public ReservationPage listReservations(
      long tenantId, Long customerId, String status, int pageNo, int pageSize) throws SQLException {
    int safePageNo = Math.max(1, pageNo);
    int safePageSize = Math.min(200, Math.max(1, pageSize));
    int offset = (safePageNo - 1) * safePageSize;

    StringBuilder where = new StringBuilder(" WHERE tenant_id = ?");
    List<Object> params = new ArrayList<>();
    params.add(tenantId);
    if (customerId != null) {
      where.append(" AND customer_id = ?");
      params.add(customerId);
    }
    if (status != null && !status.isBlank()) {
      where.append(" AND status = ?");
      params.add(status.trim());
    }

    try (Connection conn = dataSource.getConnection()) {
      long total = 0L;
      try (PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM reservation" + where)) {
        for (int i = 0; i < params.size(); i++) {
          ps.setObject(i + 1, params.get(i));
        }
        try (ResultSet rs = ps.executeQuery()) {
          if (rs.next()) {
            total = rs.getLong(1);
          }
        }
      }

      List<ReservationSummary> items = new ArrayList<>();
      String sql = "SELECT id, reservation_no, customer_id, quotation_version_id, hold_expire_at, "
          + "status, converted_agreement_id, version, created_at, updated_at FROM reservation"
          + where + " ORDER BY id DESC LIMIT ? OFFSET ?";
      try (PreparedStatement ps = conn.prepareStatement(sql)) {
        int idx = 1;
        for (Object p : params) {
          ps.setObject(idx++, p);
        }
        ps.setInt(idx++, safePageSize);
        ps.setInt(idx, offset);
        try (ResultSet rs = ps.executeQuery()) {
          while (rs.next()) {
            items.add(mapSummary(rs));
          }
        }
      }
      return new ReservationPage(items, total, safePageNo, safePageSize);
    }
  }

  public Optional<ReservationDetail> findReservation(long tenantId, long reservationId) throws SQLException {
    try (Connection conn = dataSource.getConnection()) {
      ReservationSummary summary = querySummary(conn, tenantId, reservationId);
      if (summary == null) {
        return Optional.empty();
      }
      List<ReservationItemDetail> items = new ArrayList<>();
      try (PreparedStatement ps = conn.prepareStatement(
          "SELECT id, resource_unit_id, offering_id, start_time, end_time, quoted_price "
              + "FROM reservation_item WHERE tenant_id = ? AND reservation_id = ? ORDER BY id")) {
        ps.setLong(1, tenantId);
        ps.setLong(2, reservationId);
        try (ResultSet rs = ps.executeQuery()) {
          while (rs.next()) {
            items.add(new ReservationItemDetail(
                rs.getLong("id"),
                rs.getLong("resource_unit_id"),
                rs.getLong("offering_id"),
                rs.getTimestamp("start_time").toInstant(),
                rs.getTimestamp("end_time").toInstant(),
                rs.getBigDecimal("quoted_price")));
          }
        }
      }
      return Optional.of(new ReservationDetail(summary, items));
    }
  }

  public ReservationResult confirmReservation(
      long tenantId, long reservationId, Long paymentOrderId, Integer expectedVersion) throws SQLException {
    return transitionReservation(
        tenantId,
        reservationId,
        expectedVersion,
        Set.of("HELD"),
        "CONFIRMED",
        null,
        null);
  }

  public ReservationResult releaseReservation(
      long tenantId, long reservationId, String reason, Integer expectedVersion) throws SQLException {
    if (reason == null || reason.isBlank()) {
      throw new IllegalArgumentException("reason must not be blank");
    }
    return transitionReservation(
        tenantId,
        reservationId,
        expectedVersion,
        Set.of("HELD", "CONFIRMED", "COMMITTED"),
        "RELEASED",
        null,
        "RELEASED");
  }

  public ReservationResult commitReservation(
      long tenantId, long reservationId, long agreementId, String requestId, Integer expectedVersion)
      throws SQLException {
    if (requestId == null || requestId.isBlank()) {
      throw new IllegalArgumentException("requestId must not be blank");
    }
    try (Connection conn = dataSource.getConnection()) {
      ReservationSummary existing = querySummary(conn, tenantId, reservationId);
      if (existing == null) {
        throw new BusinessException(RESERVATION_NOT_FOUND);
      }
      if ("COMMITTED".equals(existing.status()) && Objects.equals(existing.convertedAgreementId(), agreementId)) {
        return new ReservationResult(existing.reservationId(), existing.reservationNo(), existing.status());
      }
    }
    return transitionReservation(
        tenantId,
        reservationId,
        expectedVersion,
        Set.of("HELD", "CONFIRMED"),
        "COMMITTED",
        agreementId,
        "OCCUPIED");
  }

  public ReservationResult expireReservation(
      long tenantId, long reservationId, String requestId, Integer expectedVersion) throws SQLException {
    if (requestId == null || requestId.isBlank()) {
      throw new IllegalArgumentException("requestId must not be blank");
    }
    try (Connection conn = dataSource.getConnection()) {
      ReservationSummary existing = querySummary(conn, tenantId, reservationId);
      if (existing == null) {
        throw new BusinessException(RESERVATION_NOT_FOUND);
      }
      if ("EXPIRED".equals(existing.status())) {
        return new ReservationResult(existing.reservationId(), existing.reservationNo(), existing.status());
      }
    }
    return transitionReservation(
        tenantId,
        reservationId,
        expectedVersion,
        Set.of("HELD"),
        "EXPIRED",
        null,
        "RELEASED");
  }

  /**
   * Lock-free batch expiry for overdue HELD reservations (safe under concurrent pods via optimistic CAS).
   */
  public int expireOverdueReservations(int batchSize) throws SQLException {
    int limit = Math.max(1, Math.min(500, batchSize));
    Instant now = clock.instant();
    List<long[]> candidates = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT tenant_id, id, version FROM reservation "
                 + "WHERE status = 'HELD' AND hold_expire_at <= ? "
                 + "ORDER BY hold_expire_at ASC LIMIT ?")) {
      ps.setTimestamp(1, Timestamp.from(now));
      ps.setInt(2, limit);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          candidates.add(new long[] {rs.getLong("tenant_id"), rs.getLong("id"), rs.getInt("version")});
        }
      }
    }
    int expired = 0;
    for (long[] row : candidates) {
      try {
        expireReservation(row[0], row[1], "reservation-expire-job", (int) row[2]);
        expired++;
      } catch (BusinessException ex) {
        if (!CommonErrors.OPTIMISTIC_LOCK_CONFLICT.code().equals(ex.error().code())) {
          throw ex;
        }
      }
    }
    return expired;
  }

  private ReservationResult transitionReservation(
      long tenantId,
      long reservationId,
      Integer expectedVersion,
      Set<String> allowedFromStatuses,
      String targetStatus,
      Long convertedAgreementId,
      String occupancyTargetStatus) throws SQLException {
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        ReservationSummary current = querySummary(conn, tenantId, reservationId);
        if (current == null) {
          conn.rollback();
          rolledBack = true;
          throw new BusinessException(RESERVATION_NOT_FOUND);
        }
        if (!allowedFromStatuses.contains(current.status())) {
          conn.rollback();
          rolledBack = true;
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        int versionToMatch = expectedVersion != null ? expectedVersion : current.version();
        String placeholders = String.join(", ", Collections.nCopies(allowedFromStatuses.size(), "?"));
        String sql = "UPDATE reservation SET status = ?, version = version + 1, updated_at = ?"
            + (convertedAgreementId != null ? ", converted_agreement_id = ?" : "")
            + " WHERE tenant_id = ? AND id = ? AND status IN (" + placeholders + ") AND version = ?";
        int updated;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
          int idx = 1;
          ps.setString(idx++, targetStatus);
          ps.setTimestamp(idx++, Timestamp.from(now));
          if (convertedAgreementId != null) {
            ps.setLong(idx++, convertedAgreementId);
          }
          ps.setLong(idx++, tenantId);
          ps.setLong(idx++, reservationId);
          for (String s : allowedFromStatuses) {
            ps.setString(idx++, s);
          }
          ps.setInt(idx, versionToMatch);
          updated = ps.executeUpdate();
        }
        if (updated != 1) {
          conn.rollback();
          rolledBack = true;
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }

        if (occupancyTargetStatus != null) {
          String occSql = "OCCUPIED".equals(occupancyTargetStatus)
              ? "UPDATE resource_occupancy SET occupancy_type = 'AGREEMENT_COMMITTED', status = 'OCCUPIED', version = version + 1 "
                  + "WHERE tenant_id = ? AND source_type = 'RESERVATION' AND source_id = ? AND status IN ('HELD', 'OCCUPIED')"
              : "UPDATE resource_occupancy SET status = ?, version = version + 1 "
                  + "WHERE tenant_id = ? AND source_type = 'RESERVATION' AND source_id = ? AND status IN ('HELD', 'OCCUPIED')";
          try (PreparedStatement ps = conn.prepareStatement(occSql)) {
            int idx = 1;
            if (!"OCCUPIED".equals(occupancyTargetStatus)) {
              ps.setString(idx++, occupancyTargetStatus);
            }
            ps.setLong(idx++, tenantId);
            ps.setLong(idx, reservationId);
            ps.executeUpdate();
          }
        }

        conn.commit();
        committed = true;
        return new ReservationResult(reservationId, current.reservationNo(), targetStatus);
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

  private static ReservationSummary querySummary(Connection conn, long tenantId, long reservationId) throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement(
        "SELECT id, reservation_no, customer_id, quotation_version_id, hold_expire_at, "
            + "status, converted_agreement_id, version, created_at, updated_at "
            + "FROM reservation WHERE tenant_id = ? AND id = ?")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, reservationId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? mapSummary(rs) : null;
      }
    }
  }

  private static ReservationSummary mapSummary(ResultSet rs) throws SQLException {
    long agId = rs.getLong("converted_agreement_id");
    Long convertedAgreementId = rs.wasNull() ? null : agId;
    return new ReservationSummary(
        rs.getLong("id"),
        rs.getString("reservation_no"),
        rs.getLong("customer_id"),
        rs.getLong("quotation_version_id"),
        rs.getTimestamp("hold_expire_at").toInstant(),
        rs.getString("status"),
        convertedAgreementId,
        rs.getInt("version"),
        rs.getTimestamp("created_at").toInstant(),
        rs.getTimestamp("updated_at").toInstant());
  }

  private Map<Long, Long> readOrInitGuardVersions(long tenantId, TreeSet<Long> resourceIds, Instant now)
      throws SQLException {
    Map<Long, Long> versions = new LinkedHashMap<>();
    try (Connection conn = dataSource.getConnection()) {
      for (Long resId : resourceIds) {
        Long ver = queryGuardVersion(conn, tenantId, resId);
        if (ver == null) {
          try (PreparedStatement ins = conn.prepareStatement(
              "INSERT INTO resource_schedule_guard (tenant_id, resource_unit_id, schedule_version, updated_at) "
                  + "VALUES (?, ?, 0, ?)")) {
            ins.setLong(1, tenantId);
            ins.setLong(2, resId);
            ins.setTimestamp(3, Timestamp.from(now));
            ins.executeUpdate();
            ver = 0L;
          } catch (SQLException dup) {
            ver = queryGuardVersion(conn, tenantId, resId);
            if (ver == null) {
              throw dup;
            }
          }
        }
        versions.put(resId, ver);
      }
    }
    return versions;
  }

  private static Long queryGuardVersion(Connection conn, long tenantId, long resourceUnitId) throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement(
        "SELECT schedule_version FROM resource_schedule_guard WHERE tenant_id = ? AND resource_unit_id = ?")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, resourceUnitId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? rs.getLong("schedule_version") : null;
      }
    }
  }

  private static boolean hasOverlappingOccupancy(
      Connection conn, long tenantId, Set<Long> resourceIds, Instant startTime, Instant endTime) throws SQLException {
    List<Long> idList = new ArrayList<>(resourceIds);
    String placeholders = String.join(", ", Collections.nCopies(idList.size(), "?"));
    String sql = "SELECT 1 FROM resource_occupancy "
        + "WHERE tenant_id = ? AND status IN ('HELD', 'OCCUPIED') "
        + "AND resource_unit_id IN (" + placeholders + ") "
        + "AND start_time < ? AND end_time > ? LIMIT 1";
    try (PreparedStatement ps = conn.prepareStatement(sql)) {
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

  private static void rollbackQuietly(Connection conn) {
    try {
      conn.rollback();
    } catch (SQLException ignored) {
    }
  }
}
