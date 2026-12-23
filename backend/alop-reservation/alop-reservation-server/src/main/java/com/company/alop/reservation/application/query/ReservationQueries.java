package com.company.alop.reservation.application.query;

public final class ReservationQueries {

  private ReservationQueries() {
  }

  public record GetReservationQuery(long tenantId, long reservationId) {
    public GetReservationQuery {
      requirePositive(tenantId, "tenantId");
      requirePositive(reservationId, "reservationId");
    }
  }

  public record CheckResourceAvailabilityQuery(long tenantId, long resourceUnitId) {
    public CheckResourceAvailabilityQuery {
      requirePositive(tenantId, "tenantId");
      requirePositive(resourceUnitId, "resourceUnitId");
    }
  }

  private static void requirePositive(long value, String field) {
    if (value <= 0) {
      throw new IllegalArgumentException(field + " must be positive");
    }
  }
}
