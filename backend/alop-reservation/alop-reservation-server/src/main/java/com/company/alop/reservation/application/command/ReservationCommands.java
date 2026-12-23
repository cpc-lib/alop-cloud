package com.company.alop.reservation.application.command;

import com.company.alop.reservation.domain.reservation.Reservation;
import java.util.List;

public final class ReservationCommands {

  private ReservationCommands() {
  }

  public record CreateReservationCommand(
      long tenantId,
      String idempotencyKey,
      String reservationNo,
      long customerId,
      long quotationVersionId,
      List<Reservation.Item> items) {
    public CreateReservationCommand {
      requireTenant(tenantId);
      requireIdempotencyKey(idempotencyKey);
      if (reservationNo == null || reservationNo.isBlank()) {
        throw new IllegalArgumentException("reservationNo must not be blank");
      }
      if (customerId <= 0 || quotationVersionId <= 0) {
        throw new IllegalArgumentException("customer and quotation identifiers must be positive");
      }
      items = List.copyOf(items == null ? List.of() : items);
      if (items.isEmpty() || items.stream().anyMatch(item -> item.tenantId() != tenantId)) {
        throw new IllegalArgumentException("items must be non-empty and tenant scoped");
      }
    }
  }

  public record ConfirmReservationCommand(long tenantId, long reservationId, String idempotencyKey) {
    public ConfirmReservationCommand {
      validateTransitionCommand(tenantId, reservationId, idempotencyKey);
    }
  }

  public record CancelReservationCommand(long tenantId, long reservationId, String idempotencyKey) {
    public CancelReservationCommand {
      validateTransitionCommand(tenantId, reservationId, idempotencyKey);
    }
  }

  public record ExpireReservationCommand(long tenantId, long reservationId, String idempotencyKey) {
    public ExpireReservationCommand {
      validateTransitionCommand(tenantId, reservationId, idempotencyKey);
    }
  }

  public record CommitReservationCommand(long tenantId, long reservationId, long agreementId,
      String sagaRequestId) {
    public CommitReservationCommand {
      requireTenant(tenantId);
      requirePositive(reservationId, "reservationId");
      requirePositive(agreementId, "agreementId");
      requireIdempotencyKey(sagaRequestId);
    }
  }

  public record ReleaseCommittedReservationCommand(long tenantId, long reservationId,
      String compensationId) {
    public ReleaseCommittedReservationCommand {
      requireTenant(tenantId);
      requirePositive(reservationId, "reservationId");
      requireIdempotencyKey(compensationId);
    }
  }

  private static void validateTransitionCommand(long tenantId, long reservationId,
      String idempotencyKey) {
    requireTenant(tenantId);
    requirePositive(reservationId, "reservationId");
    requireIdempotencyKey(idempotencyKey);
  }

  private static void requireTenant(long tenantId) {
    requirePositive(tenantId, "tenantId");
  }

  private static void requirePositive(long value, String field) {
    if (value <= 0) {
      throw new IllegalArgumentException(field + " must be positive");
    }
  }

  private static void requireIdempotencyKey(String value) {
    if (value == null || value.isBlank() || value.length() < 8 || value.length() > 128) {
      throw new IllegalArgumentException("idempotency key must contain 8 to 128 characters");
    }
  }
}
