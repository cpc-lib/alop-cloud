package com.company.alop.reservation.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.reservation.domain.availability.ResourceAvailability;
import com.company.alop.reservation.domain.conflict.ConflictScopeKey;
import com.company.alop.reservation.domain.model.HoldPolicy;
import com.company.alop.reservation.domain.model.TimeSlot;
import com.company.alop.reservation.domain.scheduleguard.ResourceScheduleGuard;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class ReservationSupportDomainTest {

  private static final Instant START = Instant.parse("2027-01-01T00:00:00Z");
  private static final Instant END = Instant.parse("2027-01-02T00:00:00Z");

  @Test
  void availabilityRejectsOnlyOverlappingSlots() {
    ResourceAvailability availability = new ResourceAvailability(501L,
        List.of(new TimeSlot(START, END)));

    assertFalse(availability.canReserve(new TimeSlot(START.plusSeconds(1), END.plusSeconds(1))));
    assertTrue(availability.canReserve(new TimeSlot(END, END.plusSeconds(3600))));
  }

  @Test
  void conflictScopeNormalizesResourceIdsForDeterministicClaims() {
    ConflictScopeKey scope = new ConflictScopeKey(10L, List.of(9L, 7L, 9L));

    assertEquals(List.of(7L, 9L), scope.resourceUnitIds());
  }

  @Test
  void scheduleGuardUsesOptimisticVersion() {
    ResourceScheduleGuard guard = new ResourceScheduleGuard(10L, 501L, 3L);

    guard.claim(3L);

    assertEquals(4L, guard.scheduleVersion());
    assertThrows(BusinessException.class, () -> guard.claim(3L));
  }

  @Test
  void holdPolicyRequiresAValidExpiryAndNonNegativeDeposit() {
    Instant now = Instant.parse("2026-12-31T00:00:00Z");
    HoldPolicy policy = new HoldPolicy(now.plusSeconds(900), true, new BigDecimal("100.00"));

    assertTrue(policy.expiresAfter(now));
    assertThrows(IllegalArgumentException.class,
        () -> new HoldPolicy(null, false, BigDecimal.ZERO));
    assertThrows(IllegalArgumentException.class,
        () -> new HoldPolicy(now.plusSeconds(1), true, new BigDecimal("-1.00")));
  }
}
