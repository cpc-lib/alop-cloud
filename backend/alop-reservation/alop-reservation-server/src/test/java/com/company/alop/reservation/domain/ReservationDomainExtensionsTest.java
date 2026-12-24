package com.company.alop.reservation.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.reservation.api.enums.ReservationStatus;
import com.company.alop.reservation.domain.model.TimeSlot;
import com.company.alop.reservation.domain.policy.HoldExpirationPolicy;
import com.company.alop.reservation.domain.policy.LateDepositPolicy;
import com.company.alop.reservation.domain.priority.ReservationConflictResolver;
import com.company.alop.reservation.domain.priority.ReservationPriority;
import com.company.alop.reservation.domain.reservation.Reservation;
import com.company.alop.reservation.domain.scheduleguard.ResourceScheduleGuard;
import com.company.alop.reservation.domain.service.ReservationConflictDomainService;
import com.company.alop.reservation.domain.specification.ReservationEligibilitySpecification;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ReservationDomainExtensionsTest {

  private static final Instant T0 = Instant.parse("2027-01-01T10:00:00Z");
  private static final Instant T1 = Instant.parse("2027-01-01T12:00:00Z");
  private static final Instant T2 = Instant.parse("2027-01-01T14:00:00Z");

  @Test
  void holdExpirationPolicyComputesExpiryReminderAndTriggerKey() {
    HoldExpirationPolicy policy = HoldExpirationPolicy.defaultPolicy();
    Instant expireAt = policy.calculateExpiry(T0);

    assertEquals(T1, expireAt);
    assertEquals(T1.minus(Duration.ofMinutes(15)), policy.calculateReminderAt(expireAt));
    assertFalse(policy.isReminderDue(expireAt, T1.minus(Duration.ofMinutes(16))));
    assertTrue(policy.isReminderDue(expireAt, T1.minus(Duration.ofMinutes(15))));
    assertFalse(policy.isReminderDue(expireAt, T1));
    assertTrue(policy.isExpired(expireAt, T1));
    assertEquals(
        "reservation-expiring:10:99:" + expireAt.toEpochMilli(),
        policy.reminderTriggerKey(10L, 99L, expireAt));
  }

  @Test
  void lateDepositPolicyNeverReactivatesTerminalStates() {
    assertFalse(LateDepositPolicy.evaluate(ReservationStatus.HELD).isOrphan());
    assertFalse(LateDepositPolicy.evaluate(ReservationStatus.CONFIRMED).isOrphan());

    LateDepositPolicy.Decision expired = LateDepositPolicy.evaluate(ReservationStatus.EXPIRED);
    assertTrue(expired.isOrphan());
    assertEquals(LateDepositPolicy.ORPHAN_TASK_TYPE, expired.taskType());

    assertTrue(LateDepositPolicy.evaluate(ReservationStatus.CANCELLED).isOrphan());
    assertTrue(LateDepositPolicy.evaluate(ReservationStatus.CONVERTED).isOrphan());
  }

  @Test
  void conflictResolverOrdersByPriorityTimestampThenIdAndRejectsCrossTenant() {
    var standardEarly = new ReservationConflictResolver.Candidate(10L, 1L, ReservationPriority.STANDARD, T0);
    var vipLate = new ReservationConflictResolver.Candidate(10L, 2L, ReservationPriority.VIP, T1);
    var vipTieEarly = new ReservationConflictResolver.Candidate(10L, 3L, ReservationPriority.VIP, T0);
    var otherTenant = new ReservationConflictResolver.Candidate(20L, 4L, ReservationPriority.URGENT_HOLD, T0);

    assertEquals(vipLate, ReservationConflictResolver.selectWinner(standardEarly, vipLate));
    assertEquals(vipTieEarly, ReservationConflictResolver.selectWinner(vipLate, vipTieEarly));
    assertThrows(IllegalArgumentException.class,
        () -> ReservationConflictResolver.selectWinner(standardEarly, otherTenant));
  }

  @Test
  void conflictDomainServiceChecksHalfOpenOverlapAcrossConflictGroupAndClaimsGuardsSorted() {
    var service = new ReservationConflictDomainService();
    var occupied = Map.of(
        200L, List.of(new TimeSlot(T0, T1)));

    // Overlapping with peer resource 200 inside [T0, T1)
    var conflict = service.checkAvailability(
        10L, 100L, Set.of(200L, 300L), new TimeSlot(T0.plusSeconds(1800), T2), occupied);
    assertFalse(conflict.available());
    assertEquals(List.of(200L), conflict.conflictingResourceUnitIds());
    assertEquals(List.of(100L, 200L, 300L), conflict.scopeKey().resourceUnitIds());

    // Touching boundary [T1, T2) is NOT overlapping
    var touching = service.checkAvailability(
        10L, 100L, Set.of(200L), new TimeSlot(T1, T2), occupied);
    assertTrue(touching.available());
    assertTrue(touching.conflictingResourceUnitIds().isEmpty());

    // Deterministic sorted schedule guard claim
    var guardB = new ResourceScheduleGuard(10L, 300L, 2L);
    var guardA = new ResourceScheduleGuard(10L, 100L, 5L);
    Map<Long, Long> claimed = service.claimGuardsSorted(10L, List.of(guardB, guardA));
    assertEquals(List.of(100L, 300L), List.copyOf(claimed.keySet()));
    assertEquals(6L, claimed.get(100L));
    assertEquals(3L, claimed.get(300L));

    var foreignGuard = new ResourceScheduleGuard(99L, 400L, 0L);
    assertThrows(IllegalArgumentException.class,
        () -> service.claimGuardsSorted(10L, List.of(guardA, foreignGuard)));
  }

  @Test
  void eligibilitySpecificationEnforcesAllV7Invariants() {
    var spec = new ReservationEligibilitySpecification();
    var validItem = new Reservation.Item(10L, 101L, new TimeSlot(T0, T1));

    var ok = spec.isSatisfiedBy(new ReservationEligibilitySpecification.Context(
        10L, true, false, true, T2, T1, List.of(validItem)));
    assertTrue(ok.satisfied());
    assertNull(ok.errorCode());

    assertEquals(ReservationEligibilitySpecification.ERR_CUSTOMER_INACTIVE,
        spec.isSatisfiedBy(new ReservationEligibilitySpecification.Context(
            10L, false, false, true, T2, T1, List.of(validItem))).errorCode());

    assertEquals(ReservationEligibilitySpecification.ERR_CUSTOMER_BLACKLISTED,
        spec.isSatisfiedBy(new ReservationEligibilitySpecification.Context(
            10L, true, true, true, T2, T1, List.of(validItem))).errorCode());

    assertEquals(ReservationEligibilitySpecification.ERR_QUOTATION_NOT_ACCEPTED,
        spec.isSatisfiedBy(new ReservationEligibilitySpecification.Context(
            10L, true, false, false, T2, T1, List.of(validItem))).errorCode());

    assertEquals(ReservationEligibilitySpecification.ERR_QUOTATION_EXPIRED,
        spec.isSatisfiedBy(new ReservationEligibilitySpecification.Context(
            10L, true, false, true, T1, T1, List.of(validItem))).errorCode());

    assertEquals(ReservationEligibilitySpecification.ERR_ITEMS_EMPTY,
        spec.isSatisfiedBy(new ReservationEligibilitySpecification.Context(
            10L, true, false, true, T2, T1, List.of())).errorCode());

    var foreignItem = new Reservation.Item(99L, 101L, new TimeSlot(T0, T1));
    assertEquals(ReservationEligibilitySpecification.ERR_TENANT_MISMATCH,
        spec.isSatisfiedBy(new ReservationEligibilitySpecification.Context(
            10L, true, false, true, T2, T1, List.of(validItem, foreignItem))).errorCode());
  }
}
