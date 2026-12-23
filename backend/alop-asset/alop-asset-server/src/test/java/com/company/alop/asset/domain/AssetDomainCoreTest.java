package com.company.alop.asset.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.asset.api.enums.AssetStatus;
import com.company.alop.asset.api.enums.MeterScope;
import com.company.alop.asset.api.enums.ParkingType;
import com.company.alop.asset.api.enums.ReadingMode;
import com.company.alop.asset.api.enums.ResourcePhysicalStatus;
import com.company.alop.asset.api.enums.ResourceSaleStatus;
import com.company.alop.asset.api.enums.UtilityType;
import com.company.alop.asset.api.enums.UtilityUnit;
import com.company.alop.asset.domain.asset.Asset;
import com.company.alop.asset.domain.conflictgroup.ResourceConflictGroup;
import com.company.alop.asset.domain.meter.MeterBinding;
import com.company.alop.asset.domain.meter.MeterReading;
import com.company.alop.asset.domain.meter.UtilityMeter;
import com.company.alop.asset.domain.model.ScheduleInterval;
import com.company.alop.asset.domain.parking.ParkingSpaceProfile;
import com.company.alop.asset.domain.resourceunit.ResourceUnit;
import com.company.alop.asset.domain.specification.MeterReadingSpecification;
import com.company.alop.asset.domain.specification.ResourceAvailabilitySpecification;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AssetDomainCoreTest {

  private static final Instant START = Instant.parse("2027-01-01T00:00:00Z");
  private static final Instant END = Instant.parse("2027-01-02T00:00:00Z");

  @Test
  void followsAssetApprovalStateMachineAndIncrementsOptimisticVersion() {
    Asset asset = Asset.draft(1L, 10L, "A-1", "Tower");

    asset.submit();
    asset.approve();

    assertEquals(AssetStatus.APPROVED, asset.status());
    assertEquals(2, asset.version());
    assertThrows(IllegalStateException.class, asset::activate);
  }

  @Test
  void treatsTouchingIntervalsAsNonOverlappingAndExpandsConflictScope() {
    ScheduleInterval first = new ScheduleInterval(START, END);
    ScheduleInterval second = new ScheduleInterval(END, END.plusSeconds(3600));
    ResourceConflictGroup group = new ResourceConflictGroup(1L, 10L, "CG-1");
    group.addMember(101L);
    group.addMember(102L);

    assertFalse(first.overlaps(second));
    assertEquals(Set.of(101L, 102L), group.conflictScope(101L));
    assertEquals(Set.of(999L), group.conflictScope(999L));
  }

  @Test
  void refusesUnavailableResourceOrOverlappingConflictScope() {
    ResourceUnit resource = new ResourceUnit(101L, 10L, 1L, null, "R-101", "Room 101", "ROOM",
        new BigDecimal("10.00"), 2, true, false,
        ResourcePhysicalStatus.AVAILABLE, ResourceSaleStatus.NOT_FOR_SALE, 0);
    ScheduleInterval requested = new ScheduleInterval(START, END);

    assertTrue(ResourceAvailabilitySpecification.isSatisfiedBy(resource, requested, List.of(), List.of()));
    assertFalse(ResourceAvailabilitySpecification.isSatisfiedBy(resource, requested,
        List.of(new ScheduleInterval(START.plusSeconds(1), END.plusSeconds(1))), List.of()));
    assertFalse(ResourceAvailabilitySpecification.isSatisfiedBy(resource, requested, List.of(),
        List.of(new ScheduleInterval(START.plusSeconds(1), END.plusSeconds(1)))));
  }

  @Test
  void calculatesMeterUsageWithMultiplierAndCorrectsByCreatingNewVersion() {
    UtilityMeter meter = new UtilityMeter(2L, 10L, "E-1", UtilityType.ELECTRICITY, UtilityUnit.KWH,
        MeterScope.RESOURCE, ReadingMode.MANUAL, new BigDecimal("1.50"), "SN-1");
    MeterReading reading = MeterReading.draft(3L, 10L, meter.id(),
        new ScheduleInterval(START, END), new BigDecimal("100.000000"),
        new BigDecimal("250.000000"), meter.multiplier(), 1, null);
    reading.submit();
    reading.verify();
    reading.markBilled();
    assertTrue(MeterReadingSpecification.isBillable(reading));

    MeterReading.Correction correction = reading.correct(4L,
        new BigDecimal("100.000000"), new BigDecimal("240.000000"), meter.multiplier());

    assertEquals(new BigDecimal("225.000000"), reading.consumption());
    assertEquals(MeterReading.Status.CORRECTED, correction.oldReading().status());
    assertEquals(MeterReading.Status.DRAFT, correction.newReading().status());
    assertEquals(new BigDecimal("210.000000"), correction.newReading().consumption());
    assertFalse(MeterReadingSpecification.isBillable(reading));
    assertFalse(MeterReadingSpecification.isBillable(correction.newReading()));
  }

  @Test
  void validatesMeterBindingAndParkingTypeInvariants() {
    assertThrows(IllegalArgumentException.class, () -> new UtilityMeter(
        2L, 10L, "W-1", UtilityType.WATER, UtilityUnit.KWH,
        MeterScope.RESOURCE, ReadingMode.MANUAL, BigDecimal.ONE, null));
    assertThrows(IllegalArgumentException.class, () -> new MeterBinding(
        1L, 10L, 2L, null, null, 101L,
        com.company.alop.asset.api.enums.AllocationMethod.FIXED_RATIO, null,
        new ScheduleInterval(START, END)));
    assertThrows(IllegalArgumentException.class, () -> new ParkingSpaceProfile(
        5L, 10L, 101L, "P-1", "B1", "-1", ParkingType.EV_CHARGING,
        true, false, null, "SUV", 0));
  }
}
