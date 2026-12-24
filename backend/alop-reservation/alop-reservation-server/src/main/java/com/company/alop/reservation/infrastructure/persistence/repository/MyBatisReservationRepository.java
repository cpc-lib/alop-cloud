package com.company.alop.reservation.infrastructure.persistence.repository;

import com.company.alop.reservation.domain.repository.ReservationRepository;
import com.company.alop.reservation.domain.reservation.Reservation;
import com.company.alop.reservation.infrastructure.persistence.converter.ReservationPersistenceConverter;
import com.company.alop.reservation.infrastructure.persistence.entity.ReservationEntity;
import com.company.alop.reservation.infrastructure.persistence.entity.ReservationItemEntity;
import com.company.alop.reservation.infrastructure.persistence.mapper.ReservationMapper;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/** MyBatis-Plus + XML repository implementing {@link ReservationRepository} with tenant isolation. */
public final class MyBatisReservationRepository implements ReservationRepository {

  private final SqlSessionFactory sqlSessionFactory;
  private final Clock clock;

  public MyBatisReservationRepository(SqlSessionFactory sqlSessionFactory, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @Override
  public Optional<Reservation> findById(long tenantId, long reservationId) {
    if (tenantId <= 0 || reservationId <= 0) {
      throw new IllegalArgumentException("tenantId and reservationId must be positive");
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      ReservationMapper mapper = session.getMapper(ReservationMapper.class);
      Map<String, Object> row = mapper.findReservationSummary(tenantId, reservationId);
      if (row == null) {
        return Optional.empty();
      }
      List<ReservationItemEntity> items = mapper.listReservationItems(tenantId, reservationId).stream()
          .map(r -> toItemEntity(tenantId, reservationId, r))
          .toList();
      return Optional.of(ReservationPersistenceConverter.toDomain(toEntity(tenantId, row), items));
    }
  }

  @Override
  public Optional<Reservation> findByReservationNo(long tenantId, String reservationNo) {
    if (tenantId <= 0 || reservationNo == null || reservationNo.isBlank()) {
      throw new IllegalArgumentException("tenantId and reservationNo are required");
    }
    String target = reservationNo.trim();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      ReservationMapper mapper = session.getMapper(ReservationMapper.class);
      for (Map<String, Object> row : mapper.listReservations(tenantId, null, null, 200, 0)) {
        if (target.equals(col(row, "reservation_no"))) {
          long id = ((Number) col(row, "id")).longValue();
          List<ReservationItemEntity> items = mapper.listReservationItems(tenantId, id).stream()
              .map(r -> toItemEntity(tenantId, id, r))
              .toList();
          return Optional.of(ReservationPersistenceConverter.toDomain(toEntity(tenantId, row), items));
        }
      }
      return Optional.empty();
    }
  }

  @Override
  public boolean existsByReservationNo(long tenantId, String reservationNo) {
    return findByReservationNo(tenantId, reservationNo).isPresent();
  }

  @Override
  public void save(Reservation reservation) {
    Objects.requireNonNull(reservation, "reservation must not be null");
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      ReservationMapper mapper = session.getMapper(ReservationMapper.class);
      Map<String, Object> existing = mapper.findReservationSummary(reservation.tenantId(), reservation.id());
      if (existing == null) {
        mapper.insertReservation(
            reservation.id(),
            reservation.tenantId(),
            reservation.reservationNo(),
            reservation.customerId(),
            reservation.quotationVersionId(),
            now.plusHours(2),
            now);
      } else {
        int currentVersion = ((Number) col(existing, "version")).intValue();
        mapper.transitionReservationCas(
            reservation.tenantId(),
            reservation.id(),
            reservation.status().name(),
            reservation.convertedAgreementId(),
            List.of(String.valueOf(col(existing, "status"))),
            currentVersion,
            now);
      }
      session.commit();
    }
  }

  private static ReservationEntity toEntity(long tenantId, Map<String, Object> row) {
    Object agreementId = col(row, "converted_agreement_id");
    return new ReservationEntity(
        ((Number) col(row, "id")).longValue(),
        tenantId,
        String.valueOf(col(row, "reservation_no")),
        ((Number) col(row, "customer_id")).longValue(),
        ((Number) col(row, "quotation_version_id")).longValue(),
        toLocalDateTime(col(row, "hold_expire_at")),
        false,
        BigDecimal.ZERO,
        BigDecimal.ZERO,
        String.valueOf(col(row, "status")),
        agreementId == null ? null : ((Number) agreementId).longValue(),
        ((Number) col(row, "version")).intValue(),
        toLocalDateTime(col(row, "created_at")),
        toLocalDateTime(col(row, "updated_at")));
  }

  private static ReservationItemEntity toItemEntity(long tenantId, long reservationId, Map<String, Object> row) {
    Object price = col(row, "quoted_price");
    return new ReservationItemEntity(
        ((Number) col(row, "id")).longValue(),
        tenantId,
        reservationId,
        ((Number) col(row, "resource_unit_id")).longValue(),
        ((Number) col(row, "offering_id")).longValue(),
        toLocalDateTime(col(row, "start_time")),
        toLocalDateTime(col(row, "end_time")),
        price instanceof BigDecimal bd ? bd : (price == null ? BigDecimal.ZERO : new BigDecimal(price.toString())));
  }

  private static LocalDateTime toLocalDateTime(Object val) {
    if (val instanceof LocalDateTime ldt) return ldt;
    if (val instanceof Timestamp ts) return ts.toLocalDateTime();
    throw new IllegalStateException("Unexpected temporal value: " + val);
  }

  private static Object col(Map<String, Object> row, String key) {
    return row.containsKey(key) ? row.get(key) : row.get(key.toUpperCase(Locale.ROOT));
  }
}
