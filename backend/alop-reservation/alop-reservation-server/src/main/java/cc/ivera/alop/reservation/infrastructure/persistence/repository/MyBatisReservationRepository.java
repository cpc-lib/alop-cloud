package cc.ivera.alop.reservation.infrastructure.persistence.repository;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.reservation.domain.repository.ReservationRepository;
import cc.ivera.alop.reservation.domain.reservation.Reservation;
import cc.ivera.alop.reservation.infrastructure.persistence.converter.ReservationPersistenceConverter;
import cc.ivera.alop.reservation.infrastructure.persistence.entity.ReservationEntity;
import cc.ivera.alop.reservation.infrastructure.persistence.entity.ReservationItemEntity;
import cc.ivera.alop.reservation.infrastructure.persistence.entity.ReservationItemRowEntity;
import cc.ivera.alop.reservation.infrastructure.persistence.entity.ReservationRowEntity;
import cc.ivera.alop.reservation.infrastructure.persistence.mapper.ReservationMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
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
      ReservationRowEntity row = mapper.findReservationSummary(tenantId, reservationId);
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
      for (ReservationRowEntity row : mapper.listReservations(tenantId, null, null, 200, 0)) {
        if (target.equals(row.getReservationNo())) {
          long id = row.getId();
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
      ReservationRowEntity existing = mapper.findReservationSummary(reservation.tenantId(), reservation.id());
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
        int currentVersion = existing.getVersion() == null ? 0 : existing.getVersion();
        int updated = mapper.transitionReservationCas(
            reservation.tenantId(),
            reservation.id(),
            reservation.status().name(),
            reservation.convertedAgreementId(),
            List.of(existing.getStatus()),
            currentVersion,
            now);
        if (updated != 1) {
          session.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }
      session.commit();
    }
  }

  private static ReservationEntity toEntity(long tenantId, ReservationRowEntity row) {
    return new ReservationEntity(
        row.getId(),
        tenantId,
        row.getReservationNo(),
        row.getCustomerId(),
        row.getQuotationVersionId(),
        row.getHoldExpireAt(),
        false,
        BigDecimal.ZERO,
        BigDecimal.ZERO,
        row.getStatus(),
        row.getConvertedAgreementId(),
        row.getVersion() == null ? 0 : row.getVersion(),
        row.getCreatedAt(),
        row.getUpdatedAt());
  }

  private static ReservationItemEntity toItemEntity(long tenantId, long reservationId, ReservationItemRowEntity row) {
    return new ReservationItemEntity(
        row.getId(),
        tenantId,
        reservationId,
        row.getResourceUnitId(),
        row.getOfferingId(),
        row.getStartTime(),
        row.getEndTime(),
        row.getQuotedPrice() == null ? BigDecimal.ZERO : row.getQuotedPrice());
  }
}
