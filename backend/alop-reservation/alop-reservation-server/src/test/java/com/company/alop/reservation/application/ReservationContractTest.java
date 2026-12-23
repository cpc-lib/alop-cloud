package com.company.alop.reservation.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.company.alop.reservation.api.event.ReservationEventType;
import com.company.alop.reservation.application.command.ReservationCommands;
import com.company.alop.reservation.application.query.ReservationQueries;
import com.company.alop.reservation.domain.event.ReservationEvent;
import com.company.alop.reservation.domain.model.TimeSlot;
import com.company.alop.reservation.domain.reservation.Reservation;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class ReservationContractTest {

  @Test
  void createCommandCarriesAnIdempotencyKeyAndTenantScope() {
    Reservation.Item item = new Reservation.Item(10L, 501L,
        new TimeSlot(Instant.parse("2027-01-01T00:00:00Z"),
            Instant.parse("2027-01-02T00:00:00Z")));

    ReservationCommands.CreateReservationCommand command =
        new ReservationCommands.CreateReservationCommand(10L, "idem-1234", "RES-1", 20L, 30L,
            List.of(item));

    assertEquals(10L, command.tenantId());
    assertEquals("idem-1234", command.idempotencyKey());
    assertThrows(IllegalArgumentException.class,
        () -> new ReservationCommands.CreateReservationCommand(0L, "idem-1234", "RES-1", 20L, 30L,
            List.of(item)));
    assertThrows(IllegalArgumentException.class,
        () -> new ReservationCommands.CreateReservationCommand(10L, "short", "RES-1", 20L, 30L,
            List.of(item)));
  }

  @Test
  void queriesCannotBeConstructedWithoutTenantScope() {
    assertEquals(501L, new ReservationQueries.CheckResourceAvailabilityQuery(10L, 501L).resourceUnitId());
    assertThrows(IllegalArgumentException.class,
        () -> new ReservationQueries.GetReservationQuery(0L, 1L));
  }

  @Test
  void eventEnvelopeIncludesTenantAggregateAndVersion() {
    ReservationEvent event = new ReservationEvent("evt-1", 10L, 501L, 2,
        ReservationEventType.RESERVATION_CREATED, Instant.parse("2027-01-01T00:00:00Z"));

    assertEquals(ReservationEventType.RESERVATION_CREATED, event.type());
    assertEquals(2, event.aggregateVersion());
    assertThrows(IllegalArgumentException.class,
        () -> new ReservationEvent("evt-1", 0L, 501L, 2,
            ReservationEventType.RESERVATION_CREATED, event.occurredAt()));
  }
}
