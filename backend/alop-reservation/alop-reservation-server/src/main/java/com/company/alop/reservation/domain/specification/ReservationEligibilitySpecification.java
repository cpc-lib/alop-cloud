package com.company.alop.reservation.domain.specification;

import com.company.alop.reservation.domain.reservation.Reservation;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Pure domain specification enforcing V7.0 §8 reservation invariants:
 * customer active and not blacklisted, quotation accepted and not expired,
 * non-empty items all belonging to the same tenant.
 */
public final class ReservationEligibilitySpecification {

  public static final String ERR_CUSTOMER_INACTIVE = "RESERVATION_CUSTOMER_INACTIVE";
  public static final String ERR_CUSTOMER_BLACKLISTED = "RESERVATION_CUSTOMER_BLACKLISTED";
  public static final String ERR_QUOTATION_NOT_ACCEPTED = "RESERVATION_QUOTATION_NOT_ACCEPTED";
  public static final String ERR_QUOTATION_EXPIRED = "RESERVATION_QUOTATION_EXPIRED";
  public static final String ERR_ITEMS_EMPTY = "RESERVATION_ITEMS_EMPTY";
  public static final String ERR_TENANT_MISMATCH = "RESERVATION_ITEM_TENANT_MISMATCH";

  public record Context(
      long tenantId,
      boolean customerActive,
      boolean customerBlacklisted,
      boolean quotationAccepted,
      Instant quotationExpiresAt,
      Instant now,
      List<Reservation.Item> items) {

    public Context {
      if (tenantId <= 0) {
        throw new IllegalArgumentException("tenantId must be positive");
      }
      Objects.requireNonNull(quotationExpiresAt, "quotationExpiresAt must not be null");
      Objects.requireNonNull(now, "now must not be null");
      items = List.copyOf(items == null ? List.of() : items);
    }
  }

  public record Result(boolean satisfied, String errorCode, String message) {
    public static Result ok() {
      return new Result(true, null, null);
    }

    public static Result fail(String errorCode, String message) {
      return new Result(false, errorCode, message);
    }
  }

  public Result isSatisfiedBy(Context context) {
    Objects.requireNonNull(context, "context must not be null");
    if (!context.customerActive()) {
      return Result.fail(ERR_CUSTOMER_INACTIVE, "Customer must be active to create a reservation");
    }
    if (context.customerBlacklisted()) {
      return Result.fail(ERR_CUSTOMER_BLACKLISTED, "Blacklisted customer cannot create a reservation");
    }
    if (!context.quotationAccepted()) {
      return Result.fail(ERR_QUOTATION_NOT_ACCEPTED, "Quotation version must be accepted");
    }
    if (!context.quotationExpiresAt().isAfter(context.now())) {
      return Result.fail(ERR_QUOTATION_EXPIRED, "Quotation version has expired");
    }
    if (context.items().isEmpty()) {
      return Result.fail(ERR_ITEMS_EMPTY, "Reservation must contain at least one item");
    }
    for (Reservation.Item item : context.items()) {
      if (item.tenantId() != context.tenantId()) {
        return Result.fail(ERR_TENANT_MISMATCH, "All reservation items must belong to the reservation tenant");
      }
    }
    return Result.ok();
  }
}
