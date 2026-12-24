package com.company.alop.reservation.domain.service;

import com.company.alop.reservation.domain.availability.ResourceAvailability;
import com.company.alop.reservation.domain.conflict.ConflictScopeKey;
import com.company.alop.reservation.domain.model.TimeSlot;
import com.company.alop.reservation.domain.scheduleguard.ResourceScheduleGuard;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Pure domain service evaluating {@code [start, end)} overlap and conflict-group mutual exclusion
 * across target resources and their peers, plus deterministic sorted schedule-guard claiming.
 */
public final class ReservationConflictDomainService {

  public record ConflictCheckResult(
      boolean available,
      List<Long> conflictingResourceUnitIds,
      ConflictScopeKey scopeKey) {
  }

  public ConflictCheckResult checkAvailability(
      long tenantId,
      long targetResourceUnitId,
      Set<Long> conflictPeerResourceIds,
      TimeSlot requestedSlot,
      Map<Long, List<TimeSlot>> occupiedSlotsByResource) {
    if (tenantId <= 0 || targetResourceUnitId <= 0) {
      throw new IllegalArgumentException("tenantId and targetResourceUnitId must be positive");
    }
    Objects.requireNonNull(requestedSlot, "requestedSlot must not be null");
    Map<Long, List<TimeSlot>> occupancy = occupiedSlotsByResource == null
        ? Map.of()
        : occupiedSlotsByResource;

    Set<Long> allResourceIds = new LinkedHashSet<>();
    allResourceIds.add(targetResourceUnitId);
    if (conflictPeerResourceIds != null) {
      for (Long peerId : conflictPeerResourceIds) {
        if (peerId != null && peerId > 0) {
          allResourceIds.add(peerId);
        }
      }
    }
    ConflictScopeKey scopeKey = new ConflictScopeKey(tenantId, List.copyOf(allResourceIds));
    List<Long> conflicts = new ArrayList<>();
    for (Long resourceId : scopeKey.resourceUnitIds()) {
      ResourceAvailability availability = new ResourceAvailability(
          resourceId, occupancy.getOrDefault(resourceId, List.of()));
      if (!availability.canReserve(requestedSlot)) {
        conflicts.add(resourceId);
      }
    }
    return new ConflictCheckResult(conflicts.isEmpty(), List.copyOf(conflicts), scopeKey);
  }

  /**
   * Claims optimistic-CAS schedule guards in strictly ascending {@code resourceUnitId} order.
   * Ensures multi-resource reservations execute with deterministic lock-free ordering.
   */
  public Map<Long, Long> claimGuardsSorted(
      long tenantId,
      Collection<ResourceScheduleGuard> guards) {
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    Objects.requireNonNull(guards, "guards must not be null");
    List<ResourceScheduleGuard> sorted = guards.stream()
        .peek(g -> {
          if (g.tenantId() != tenantId) {
            throw new IllegalArgumentException("all schedule guards must belong to the same tenant");
          }
        })
        .sorted((a, b) -> Long.compare(a.resourceUnitId(), b.resourceUnitId()))
        .toList();

    Map<Long, Long> claimedVersions = new LinkedHashMap<>();
    for (ResourceScheduleGuard guard : sorted) {
      long expected = guard.scheduleVersion();
      guard.claim(expected);
      claimedVersions.put(guard.resourceUnitId(), guard.scheduleVersion());
    }
    return claimedVersions;
  }
}
