package com.company.alop.reservation.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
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
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicLong;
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

  public ReservationService(DataSource dataSource) {
    this(dataSource, new AtomicLong(System.currentTimeMillis() * 1000L)::incrementAndGet, Clock.systemUTC());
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
