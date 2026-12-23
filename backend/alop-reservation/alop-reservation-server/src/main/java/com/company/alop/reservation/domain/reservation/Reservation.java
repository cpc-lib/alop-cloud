package com.company.alop.reservation.domain.reservation;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.reservation.api.enums.ReservationStatus;
import com.company.alop.reservation.domain.model.ReservationErrors;
import com.company.alop.reservation.domain.model.TimeSlot;
import java.util.List;
import java.util.Objects;

public final class Reservation {

  private final long id;
  private final long tenantId;
  private final String reservationNo;
  private final long customerId;
  private final long quotationVersionId;
  private final List<Item> items;
  private ReservationStatus status;
  private Long convertedAgreementId;
  private int version;

  private Reservation(long id, long tenantId, String reservationNo, long customerId,
      long quotationVersionId, ReservationStatus status, List<Item> items) {
    if (id <= 0 || tenantId <= 0 || customerId <= 0 || quotationVersionId <= 0) {
      throw new IllegalArgumentException("identifiers must be positive");
    }
    if (reservationNo == null || reservationNo.isBlank()) {
      throw new IllegalArgumentException("reservationNo must not be blank");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.reservationNo = reservationNo.trim();
    this.customerId = customerId;
    this.quotationVersionId = quotationVersionId;
    this.status = Objects.requireNonNull(status, "status must not be null");
    this.items = validateItems(tenantId, items);
  }

  public static Reservation pending(long id, long tenantId, String reservationNo,
      long customerId, long quotationVersionId) {
    return new Reservation(id, tenantId, reservationNo, customerId, quotationVersionId,
        ReservationStatus.PENDING, List.of());
  }

  public static Reservation held(long id, long tenantId, String reservationNo,
      long customerId, long quotationVersionId, List<Item> items) {
    if (items == null || items.isEmpty()) {
      throw new IllegalArgumentException("reservation must contain at least one item");
    }
    return new Reservation(id, tenantId, reservationNo, customerId, quotationVersionId,
        ReservationStatus.HELD, items);
  }

  public void hold() {
    transition(ReservationStatus.HELD);
  }

  public void confirm() {
    transition(ReservationStatus.CONFIRMED);
  }

  public void expire() {
    transition(ReservationStatus.EXPIRED);
  }

  public void cancel() {
    transition(ReservationStatus.CANCELLED);
  }

  public void convert(long agreementId) {
    if (agreementId <= 0) {
      throw new IllegalArgumentException("agreementId must be positive");
    }
    transition(ReservationStatus.CONVERTED);
    convertedAgreementId = agreementId;
  }

  private void transition(ReservationStatus target) {
    if (!ReservationStateMachine.canTransition(status, target)) {
      throw new BusinessException(ReservationErrors.INVALID_STATE);
    }
    status = target;
    version++;
  }

  private static List<Item> validateItems(long tenantId, List<Item> items) {
    List<Item> copy = List.copyOf(items == null ? List.of() : items);
    for (Item item : copy) {
      if (item.tenantId() != tenantId) {
        throw new IllegalArgumentException("all reservation items must belong to the reservation tenant");
      }
    }
    return copy;
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public String reservationNo() { return reservationNo; }
  public long customerId() { return customerId; }
  public long quotationVersionId() { return quotationVersionId; }
  public List<Item> items() { return items; }
  public ReservationStatus status() { return status; }
  public Long convertedAgreementId() { return convertedAgreementId; }
  public int version() { return version; }

  public record Item(long tenantId, long resourceUnitId, TimeSlot slot) {
    public Item {
      if (tenantId <= 0 || resourceUnitId <= 0) {
        throw new IllegalArgumentException("item identifiers must be positive");
      }
      Objects.requireNonNull(slot, "slot must not be null");
    }
  }
}
