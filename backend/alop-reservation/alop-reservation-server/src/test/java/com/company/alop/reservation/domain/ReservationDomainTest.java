package com.company.alop.reservation.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.reservation.api.enums.ReservationStatus;
import com.company.alop.reservation.domain.model.TimeSlot;
import com.company.alop.reservation.domain.reservation.Reservation;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class ReservationDomainTest {

  private static final Instant START = Instant.parse("2027-01-01T00:00:00Z");
  private static final Instant END = Instant.parse("2027-01-02T00:00:00Z");

  @Test
  void followsTheFrozenReservationStateMachine() {
    Reservation reservation = Reservation.pending(1L, 10L, "RES-1", 20L, 30L);

    reservation.hold();
    reservation.confirm();
    reservation.convert(40L);

    assertEquals(ReservationStatus.CONVERTED, reservation.status());
    assertThrows(BusinessException.class, reservation::cancel);
  }

  @Test
  void rejectsTransitionsThatSkipRequiredStates() {
    Reservation reservation = Reservation.pending(1L, 10L, "RES-2", 20L, 30L);

    assertThrows(BusinessException.class, () -> reservation.confirm());
    assertThrows(BusinessException.class, () -> reservation.convert(40L));
  }

  @Test
  void treatsTouchingTimeSlotsAsNonOverlapping() {
    TimeSlot first = new TimeSlot(START, END);
    TimeSlot second = new TimeSlot(END, END.plusSeconds(3600));

    assertFalse(first.overlaps(second));
  }

  @Test
  void rejectsReservationItemsFromAnotherTenant() {
    assertThrows(IllegalArgumentException.class, () -> Reservation.held(
        1L, 10L, "RES-3", 20L, 30L,
        List.of(new Reservation.Item(99L, 501L, new TimeSlot(START, END)))))
        .getMessage();
  }
}
