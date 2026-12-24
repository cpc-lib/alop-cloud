package com.company.alop.reservation.infrastructure.persistence.converter;

import com.company.alop.reservation.domain.model.TimeSlot;
import com.company.alop.reservation.domain.reservation.Reservation;
import com.company.alop.reservation.domain.scheduleguard.ResourceScheduleGuard;
import com.company.alop.reservation.infrastructure.persistence.entity.ReservationEntity;
import com.company.alop.reservation.infrastructure.persistence.entity.ReservationItemEntity;
import com.company.alop.reservation.infrastructure.persistence.entity.ResourceScheduleGuardEntity;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;

/**
 * Bidirectional converter between persistence entities and domain aggregates/value objects.
 * All temporal conversions use UTC explicitly.
 */
public final class ReservationPersistenceConverter {

  private ReservationPersistenceConverter() {
  }

  public static Reservation toDomain(ReservationEntity entity, List<ReservationItemEntity> itemEntities) {
    Objects.requireNonNull(entity, "entity must not be null");
    List<Reservation.Item> items = (itemEntities == null ? List.<ReservationItemEntity>of() : itemEntities)
        .stream()
        .map(ReservationPersistenceConverter::toDomainItem)
        .toList();

    String status = entity.status() == null ? "PENDING" : entity.status().trim().toUpperCase();
    if ("PENDING".equals(status)) {
      return Reservation.pending(
          entity.id(), entity.tenantId(), entity.reservationNo(),
          entity.customerId(), entity.quotationVersionId());
    }
    Reservation reservation = Reservation.held(
        entity.id(), entity.tenantId(), entity.reservationNo(),
        entity.customerId(), entity.quotationVersionId(), items);
    switch (status) {
      case "HELD" -> { }
      case "CONFIRMED" -> reservation.confirm();
      case "EXPIRED" -> reservation.expire();
      case "CANCELLED", "RELEASED" -> reservation.cancel();
      case "CONVERTED", "COMMITTED" -> {
        reservation.confirm();
        long agreementId = entity.convertedAgreementId() != null ? entity.convertedAgreementId() : 0L;
        if (agreementId > 0) {
          reservation.convert(agreementId);
        }
      }
      default -> throw new IllegalArgumentException("Unsupported reservation status: " + entity.status());
    }
    return reservation;
  }

  public static Reservation.Item toDomainItem(ReservationItemEntity entity) {
    Objects.requireNonNull(entity, "entity must not be null");
    TimeSlot slot = new TimeSlot(toInstant(entity.startTime()), toInstant(entity.endTime()));
    return new Reservation.Item(entity.tenantId(), entity.resourceUnitId(), slot);
  }

  public static ResourceScheduleGuard toDomainGuard(ResourceScheduleGuardEntity entity) {
    Objects.requireNonNull(entity, "entity must not be null");
    return new ResourceScheduleGuard(
        entity.tenantId(), entity.resourceUnitId(), entity.scheduleVersion());
  }

  public static ResourceScheduleGuardEntity toGuardEntity(ResourceScheduleGuard guard, Instant updatedAt) {
    Objects.requireNonNull(guard, "guard must not be null");
    Objects.requireNonNull(updatedAt, "updatedAt must not be null");
    return new ResourceScheduleGuardEntity(
        guard.tenantId(), guard.resourceUnitId(), guard.scheduleVersion(), toUtc(updatedAt));
  }

  public static Instant toInstant(LocalDateTime dateTime) {
    Objects.requireNonNull(dateTime, "dateTime must not be null");
    return dateTime.toInstant(ZoneOffset.UTC);
  }

  public static LocalDateTime toUtc(Instant instant) {
    Objects.requireNonNull(instant, "instant must not be null");
    return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }
}
