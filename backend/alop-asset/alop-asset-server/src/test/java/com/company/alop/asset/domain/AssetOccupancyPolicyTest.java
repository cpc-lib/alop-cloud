package com.company.alop.asset.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.asset.api.enums.ResourcePhysicalStatus;
import com.company.alop.asset.api.enums.ResourceSaleStatus;
import com.company.alop.asset.domain.conflictgroup.ResourceConflictGroup;
import com.company.alop.asset.domain.model.ScheduleInterval;
import com.company.alop.asset.domain.occupancy.AvailabilityWindow;
import com.company.alop.asset.domain.occupancy.OccupancyProjection;
import com.company.alop.asset.domain.occupancy.OccupancySourceType;
import com.company.alop.asset.domain.occupancy.OccupancyStatus;
import com.company.alop.asset.domain.policy.ConflictGroupPolicy;
import com.company.alop.asset.domain.policy.ReusabilityPolicy;
import com.company.alop.asset.domain.resourceunit.ResourceUnit;
import com.company.alop.asset.domain.service.AvailabilityEvaluationDomainService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AssetOccupancyPolicyTest {

  private static final Instant S1 = Instant.parse("2026-03-01T10:00:00Z");
  private static final Instant E1 = Instant.parse("2026-03-01T12:00:00Z");
  private static final Instant S2 = Instant.parse("2026-03-01T12:00:00Z");
  private static final Instant E2 = Instant.parse("2026-03-01T14:00:00Z");

  private static ResourceUnit room(long id, long tenantId, ResourcePhysicalStatus p, ResourceSaleStatus s) {
    return new ResourceUnit(id, tenantId, 10L, null, "R-" + id, "Room " + id, "ROOM",
        new BigDecimal("30.0"), 2, true, true, p, s, 0);
  }

  @Test
  void conflictGroupPolicyEnforcesTenantIsolation() {
    ResourceConflictGroup group = new ResourceConflictGroup(1L, 100L, "CG-1");
    ResourceUnit sameTenant = room(10L, 100L, ResourcePhysicalStatus.AVAILABLE, ResourceSaleStatus.NOT_FOR_SALE);
    ResourceUnit otherTenant = room(11L, 200L, ResourcePhysicalStatus.AVAILABLE, ResourceSaleStatus.NOT_FOR_SALE);

    ConflictGroupPolicy.validateMemberAddition(group, sameTenant);
    group.addMember(10L);
    group.addMember(12L);

    assertThrows(IllegalStateException.class, () -> ConflictGroupPolicy.validateMemberAddition(group, otherTenant));
    assertThrows(IllegalStateException.class, () -> ConflictGroupPolicy.effectiveConflictScope(group, 200L, 10L));
    assertEquals(Set.of(10L, 12L), ConflictGroupPolicy.effectiveConflictScope(group, 100L, 10L));
  }

  @Test
  void availabilityEvaluationBlocksOverlappingConflictPeerAndIgnoresReleasedOrOtherTenant() {
    ResourceUnit wholeUnit = room(10L, 100L, ResourcePhysicalStatus.AVAILABLE, ResourceSaleStatus.FOR_SALE);
    ResourceConflictGroup group = new ResourceConflictGroup(1L, 100L, "CG-WHOLE");
    group.addMember(10L);
    group.addMember(11L);

    ScheduleInterval requested = new ScheduleInterval(S1, E1);
    OccupancyProjection peerActive = new OccupancyProjection(
        1L, 100L, 11L, OccupancySourceType.RESERVATION, 901L,
        new ScheduleInterval(S1.plusSeconds(1800), E1), OccupancyStatus.ACTIVE);
    OccupancyProjection released = new OccupancyProjection(
        2L, 100L, 10L, OccupancySourceType.RESERVATION, 902L,
        requested, OccupancyStatus.RELEASED);
    OccupancyProjection otherTenantActive = new OccupancyProjection(
        3L, 200L, 10L, OccupancySourceType.RESERVATION, 903L,
        requested, OccupancyStatus.ACTIVE);

    AvailabilityEvaluationDomainService svc = new AvailabilityEvaluationDomainService();

    AvailabilityWindow blocked = svc.evaluate(wholeUnit, requested, group, List.of(peerActive));
    assertFalse(blocked.available());
    assertEquals("CONFLICT_OCCUPANCY_OVERLAP", blocked.reason());
    assertEquals(1, blocked.blockingIntervals().size());

    AvailabilityWindow freeBackToBack = svc.evaluate(
        wholeUnit, new ScheduleInterval(S2, E2), group, List.of(peerActive, released, otherTenantActive));
    assertTrue(freeBackToBack.available());
    assertEquals("AVAILABLE", freeBackToBack.reason());
  }

  @Test
  void reusabilityPolicyRejectsSoldReservedAndNonAvailable() {
    ScheduleInterval requested = new ScheduleInterval(S1, E1);
    ResourceUnit sold = room(10L, 100L, ResourcePhysicalStatus.AVAILABLE, ResourceSaleStatus.SOLD);
    ResourceUnit reserved = room(10L, 100L, ResourcePhysicalStatus.AVAILABLE, ResourceSaleStatus.SALE_RESERVED);
    ResourceUnit renovating = room(10L, 100L, ResourcePhysicalStatus.RENOVATING, ResourceSaleStatus.NOT_FOR_SALE);
    ResourceUnit ok = room(10L, 100L, ResourcePhysicalStatus.AVAILABLE, ResourceSaleStatus.FOR_SALE);

    assertFalse(ReusabilityPolicy.isReusable(sold, requested, Set.of(10L), List.of()));
    assertFalse(ReusabilityPolicy.isReusable(reserved, requested, Set.of(10L), List.of()));
    assertFalse(ReusabilityPolicy.isReusable(renovating, requested, Set.of(10L), List.of()));
    assertTrue(ReusabilityPolicy.isReusable(ok, requested, Set.of(10L), List.of()));
  }
}
