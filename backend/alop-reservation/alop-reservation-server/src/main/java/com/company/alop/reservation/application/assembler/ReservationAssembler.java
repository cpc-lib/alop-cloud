package com.company.alop.reservation.application.assembler;

import com.company.alop.reservation.api.dto.ReservationDto;
import com.company.alop.reservation.api.dto.ReservationEventPayload;
import com.company.alop.reservation.api.dto.ReservationItemDto;
import com.company.alop.reservation.api.enums.ReservationStatus;
import com.company.alop.reservation.application.service.ReservationService;
import com.company.alop.reservation.domain.event.ReservationEvent;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Assembler converting between application/domain models and API DTOs/event payloads. */
public final class ReservationAssembler {

  private ReservationAssembler() {
  }

  public static ReservationDto toDto(long tenantId, ReservationService.ReservationDetail detail) {
    Objects.requireNonNull(detail, "detail must not be null");
    ReservationService.ReservationSummary s = detail.reservation();
    List<ReservationItemDto> itemDtos = detail.items().stream()
        .map(ReservationAssembler::toItemDto)
        .toList();
    return new ReservationDto(
        s.reservationId(),
        tenantId,
        s.reservationNo(),
        s.customerId(),
        s.quotationVersionId(),
        s.holdExpireAt(),
        parseStatus(s.status()),
        s.convertedAgreementId(),
        s.version(),
        itemDtos,
        s.createdAt(),
        s.updatedAt());
  }

  public static ReservationItemDto toItemDto(ReservationService.ReservationItemDetail item) {
    Objects.requireNonNull(item, "item must not be null");
    return new ReservationItemDto(
        item.resourceUnitId(),
        item.offeringId(),
        item.startTime(),
        item.endTime(),
        item.quotedPrice(),
        Set.of());
  }

  public static ReservationEventPayload toEventPayload(
      ReservationEvent event, String reservationNo, Long agreementId) {
    Objects.requireNonNull(event, "event must not be null");
    return new ReservationEventPayload(
        event.eventId(),
        event.type(),
        event.tenantId(),
        event.reservationId(),
        reservationNo,
        event.aggregateVersion(),
        agreementId,
        event.occurredAt());
  }

  private static ReservationStatus parseStatus(String raw) {
    if (raw == null || raw.isBlank()) {
      throw new IllegalArgumentException("status must not be blank");
    }
    String normalized = raw.trim().toUpperCase();
    // Map persisted COMMITTED/RELEASED states to API enum values cleanly.
    return switch (normalized) {
      case "COMMITTED" -> ReservationStatus.CONVERTED;
      case "RELEASED" -> ReservationStatus.CANCELLED;
      default -> ReservationStatus.valueOf(normalized);
    };
  }
}
