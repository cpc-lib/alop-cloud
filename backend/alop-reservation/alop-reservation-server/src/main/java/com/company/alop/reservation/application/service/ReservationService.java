package com.company.alop.reservation.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.reservation.infrastructure.persistence.mapper.ReservationMapper;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free optimistic-CAS MyBatis-Plus + XML reservation service enforcing INV-RES-001
 * (no time overlap across target resources and conflict-group peers) via resource_schedule_guard
 * CAS + resource_occupancy. Never uses row-level locking reads.
 */
public class ReservationService {

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(33);

  public ReservationService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC());
  }

  public ReservationService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(ReservationMapper.class),
        List.of("mapper/ReservationMapper.xml")), idGenerator, clock);
  }

  public ReservationService(SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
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

    LocalDateTime now = toUtc(clock.instant());
    Map<Long, Long> expectedVersions = readOrInitGuardVersions(tenantId, guardedResourceIds, now);

    long reservationId = idGenerator.getAsLong();
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      ReservationMapper mapper = session.getMapper(ReservationMapper.class);
      try {
        for (Map.Entry<Long, Long> entry : expectedVersions.entrySet()) {
          if (mapper.bumpGuardVersionCas(tenantId, entry.getKey(), entry.getValue(), now) != 1) {
            session.rollback();
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
        }
        for (ReservationItemCmd item : items) {
          TreeSet<Long> checkIds = new TreeSet<>();
          checkIds.add(item.resourceUnitId());
          if (item.conflictPeerResourceIds() != null) {
            checkIds.addAll(item.conflictPeerResourceIds());
          }
          if (mapper.hasOverlappingOccupancy(
              tenantId, checkIds, toUtc(item.startTime()), toUtc(item.endTime())) != null) {
            session.rollback();
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
        }
        mapper.insertReservation(
            reservationId, tenantId, reservationNo.trim(), customerId, quotationVersionId, toUtc(holdExpireAt), now);
        for (ReservationItemCmd item : items) {
          mapper.insertReservationItem(
              idGenerator.getAsLong(), tenantId, reservationId, item.resourceUnitId(), item.offeringId(),
              toUtc(item.startTime()), toUtc(item.endTime()),
              item.quotedPrice() != null ? item.quotedPrice() : BigDecimal.ZERO);
          mapper.insertOccupancy(
              idGenerator.getAsLong(), tenantId, item.resourceUnitId(),
              toUtc(item.startTime()), toUtc(item.endTime()), reservationId);
        }
        session.commit();
        return new ReservationResult(reservationId, reservationNo.trim(), "HELD");
      } catch (RuntimeException | Error ex) {
        session.rollback();
        throw ex;
      }
    }
  }

  public void cancelReservation(long tenantId, long reservationId, int expectedVersion) throws SQLException {
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      ReservationMapper mapper = session.getMapper(ReservationMapper.class);
      try {
        if (mapper.cancelReservationCas(tenantId, reservationId, expectedVersion, now) != 1) {
          session.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        mapper.releaseHeldOccupancyByReservation(tenantId, reservationId);
        session.commit();
      } catch (RuntimeException | Error ex) {
        session.rollback();
        throw ex;
      }
    }
  }

  public ReservationPage listReservations(
      long tenantId, Long customerId, String status, int pageNo, int pageSize) throws SQLException {
    int safePageNo = Math.max(1, pageNo);
    int safePageSize = Math.min(200, Math.max(1, pageSize));
    int offset = (safePageNo - 1) * safePageSize;
    String cleanStatus = (status != null && !status.isBlank()) ? status.trim() : null;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      ReservationMapper mapper = session.getMapper(ReservationMapper.class);
      long total = mapper.countReservations(tenantId, customerId, cleanStatus);
      List<ReservationSummary> items = mapper.listReservations(tenantId, customerId, cleanStatus, safePageSize, offset)
          .stream()
          .map(ReservationService::mapSummary)
          .toList();
      return new ReservationPage(items, total, safePageNo, safePageSize);
    }
  }

  public Optional<ReservationDetail> findReservation(long tenantId, long reservationId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      ReservationMapper mapper = session.getMapper(ReservationMapper.class);
      Map<String, Object> row = mapper.findReservationSummary(tenantId, reservationId);
      if (row == null) {
        return Optional.empty();
      }
      ReservationSummary summary = mapSummary(row);
      List<ReservationItemDetail> items = mapper.listReservationItems(tenantId, reservationId).stream()
          .map(r -> new ReservationItemDetail(
              ((Number) col(r, "id")).longValue(),
              ((Number) col(r, "resource_unit_id")).longValue(),
              ((Number) col(r, "offering_id")).longValue(),
              toInstant(col(r, "start_time")),
              toInstant(col(r, "end_time")),
              toBigDecimal(col(r, "quoted_price"))))
          .toList();
      return Optional.of(new ReservationDetail(summary, items));
    }
  }

  public ReservationResult confirmReservation(
      long tenantId, long reservationId, Long paymentOrderId, Integer expectedVersion) throws SQLException {
    return transitionReservation(tenantId, reservationId, expectedVersion, Set.of("HELD"), "CONFIRMED", null, null);
  }

  public ReservationResult releaseReservation(
      long tenantId, long reservationId, String reason, Integer expectedVersion) throws SQLException {
    if (reason == null || reason.isBlank()) {
      throw new IllegalArgumentException("reason must not be blank");
    }
    return transitionReservation(
        tenantId, reservationId, expectedVersion,
        Set.of("HELD", "CONFIRMED", "COMMITTED"), "RELEASED", null, "RELEASED");
  }

  public ReservationResult commitReservation(
      long tenantId, long reservationId, long agreementId, String requestId, Integer expectedVersion)
      throws SQLException {
    if (requestId == null || requestId.isBlank()) {
      throw new IllegalArgumentException("requestId must not be blank");
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(ReservationMapper.class)
          .findReservationSummary(tenantId, reservationId);
      if (row == null) {
        throw new BusinessException(RESERVATION_NOT_FOUND);
      }
      ReservationSummary existing = mapSummary(row);
      if ("COMMITTED".equals(existing.status()) && Objects.equals(existing.convertedAgreementId(), agreementId)) {
        return new ReservationResult(existing.reservationId(), existing.reservationNo(), existing.status());
      }
    }
    return transitionReservation(
        tenantId, reservationId, expectedVersion, Set.of("HELD", "CONFIRMED"), "COMMITTED", agreementId, "OCCUPIED");
  }

  public ReservationResult expireReservation(
      long tenantId, long reservationId, String requestId, Integer expectedVersion) throws SQLException {
    if (requestId == null || requestId.isBlank()) {
      throw new IllegalArgumentException("requestId must not be blank");
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> row = session.getMapper(ReservationMapper.class)
          .findReservationSummary(tenantId, reservationId);
      if (row == null) {
        throw new BusinessException(RESERVATION_NOT_FOUND);
      }
      ReservationSummary existing = mapSummary(row);
      if ("EXPIRED".equals(existing.status())) {
        return new ReservationResult(existing.reservationId(), existing.reservationNo(), existing.status());
      }
    }
    return transitionReservation(
        tenantId, reservationId, expectedVersion, Set.of("HELD"), "EXPIRED", null, "RELEASED");
  }

  /** Lock-free batch expiry for overdue HELD reservations (safe under concurrent pods via optimistic CAS). */
  public int expireOverdueReservations(int batchSize) throws SQLException {
    int limit = Math.max(1, Math.min(500, batchSize));
    List<long[]> candidates = new ArrayList<>();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      for (Map<String, Object> r : session.getMapper(ReservationMapper.class)
          .listOverdueHeldReservations(toUtc(clock.instant()), limit)) {
        candidates.add(new long[] {
            ((Number) col(r, "tenant_id")).longValue(),
            ((Number) col(r, "id")).longValue(),
            ((Number) col(r, "version")).longValue()
        });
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
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      ReservationMapper mapper = session.getMapper(ReservationMapper.class);
      try {
        Map<String, Object> row = mapper.findReservationSummary(tenantId, reservationId);
        if (row == null) {
          session.rollback();
          throw new BusinessException(RESERVATION_NOT_FOUND);
        }
        ReservationSummary current = mapSummary(row);
        if (!allowedFromStatuses.contains(current.status())) {
          session.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        int versionToMatch = expectedVersion != null ? expectedVersion : current.version();
        if (mapper.transitionReservationCas(
            tenantId, reservationId, targetStatus, convertedAgreementId, allowedFromStatuses, versionToMatch, now) != 1) {
          session.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        if (occupancyTargetStatus != null) {
          mapper.updateOccupancyByReservation(tenantId, reservationId, occupancyTargetStatus);
        }
        session.commit();
        return new ReservationResult(reservationId, current.reservationNo(), targetStatus);
      } catch (RuntimeException | Error ex) {
        session.rollback();
        throw ex;
      }
    }
  }

  private Map<Long, Long> readOrInitGuardVersions(long tenantId, TreeSet<Long> resourceIds, LocalDateTime now) {
    Map<Long, Long> versions = new LinkedHashMap<>();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      ReservationMapper mapper = session.getMapper(ReservationMapper.class);
      for (Long resId : resourceIds) {
        Long ver = mapper.queryGuardVersion(tenantId, resId);
        if (ver == null) {
          try {
            mapper.insertGuard(tenantId, resId, now);
            ver = 0L;
          } catch (RuntimeException dup) {
            ver = mapper.queryGuardVersion(tenantId, resId);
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

  private static ReservationSummary mapSummary(Map<String, Object> r) {
    Object agId = col(r, "converted_agreement_id");
    return new ReservationSummary(
        ((Number) col(r, "id")).longValue(),
        (String) col(r, "reservation_no"),
        ((Number) col(r, "customer_id")).longValue(),
        ((Number) col(r, "quotation_version_id")).longValue(),
        toInstant(col(r, "hold_expire_at")),
        (String) col(r, "status"),
        agId == null ? null : ((Number) agId).longValue(),
        ((Number) col(r, "version")).intValue(),
        toInstant(col(r, "created_at")),
        toInstant(col(r, "updated_at")));
  }

  private static LocalDateTime toUtc(Instant instant) {
    return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static Instant toInstant(Object val) {
    if (val instanceof Instant i) return i;
    if (val instanceof Timestamp ts) return ts.toInstant();
    if (val instanceof LocalDateTime ldt) return ldt.toInstant(ZoneOffset.UTC);
    throw new IllegalStateException("Unexpected temporal value: " + val);
  }

  private static BigDecimal toBigDecimal(Object val) {
    if (val instanceof BigDecimal bd) return bd;
    return val == null ? BigDecimal.ZERO : new BigDecimal(val.toString());
  }

  private static Object col(Map<String, Object> row, String key) {
    return row.containsKey(key) ? row.get(key) : row.get(key.toUpperCase(Locale.ROOT));
  }
}
