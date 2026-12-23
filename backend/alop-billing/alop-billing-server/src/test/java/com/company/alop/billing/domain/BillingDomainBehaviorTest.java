package com.company.alop.billing.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.company.alop.billing.api.enums.BillStatus;
import com.company.alop.billing.api.enums.BillingPlanStatus;
import com.company.alop.billing.api.enums.CalculationType;
import com.company.alop.billing.api.enums.TariffPricingMode;
import com.company.alop.billing.api.enums.UtilityUsagePeriodStatus;
import com.company.alop.billing.domain.bill.Bill;
import com.company.alop.billing.domain.billitem.BillItem;
import com.company.alop.billing.domain.billingplan.BillingPlan;
import com.company.alop.billing.domain.parkingfee.ParkingRentCalculator;
import com.company.alop.billing.domain.propertyfee.PropertyFeeCalculator;
import com.company.alop.billing.domain.tariff.TariffTier;
import com.company.alop.billing.domain.tariff.UtilityTariffPlan;
import com.company.alop.billing.domain.utility.UtilityUsagePeriod;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BillingDomainBehaviorTest {

  @Test
  void billSumsRoundedItemsAndAllowsOnlyDraftToIssue() {
    Bill bill = new Bill(1, 10, "B-1", 20, 30,
        Instant.parse("2026-12-01T00:00:00Z"), Instant.parse("2027-01-01T00:00:00Z"),
        LocalDate.of(2026, 12, 10));
    bill.addItem(new BillItem(2, 10, "PARKING_RENT", "P1", new BigDecimal("1"),
        new BigDecimal("800.005"), BigDecimal.ZERO, 0, "{\"snapshot\":true}"));
    assertEquals(new BigDecimal("800.01"), bill.payableAmount());
    bill.issue();
    assertEquals(BillStatus.ISSUED, bill.status());
    assertThrows(IllegalArgumentException.class, () -> bill.issue());
  }

  @Test
  void billingPlanFollowsFrozenStateMachine() {
    BillingPlan plan = new BillingPlan(1, 10, 20, 1);
    assertEquals(BillingPlanStatus.DRAFT, plan.status());
    plan.activate();
    plan.complete();
    assertEquals(BillingPlanStatus.COMPLETED, plan.status());
    assertThrows(IllegalArgumentException.class, plan::cancel);
  }

  @Test
  void tieredAndTimeOfUseTariffsCalculateWithoutFloatingPointDrift() {
    UtilityTariffPlan tiered = new UtilityTariffPlan(1, 10, "W-1", TariffPricingMode.TIERED,
        List.of(new TariffTier("T1", new BigDecimal("10"), new BigDecimal("1.00")),
            new TariffTier("T2", null, new BigDecimal("2.00"))));
    assertEquals(new BigDecimal("14.00"), tiered.calculate(new BigDecimal("12")));

    UtilityTariffPlan tou = new UtilityTariffPlan(2, 10, "E-1", TariffPricingMode.TIME_OF_USE,
        List.of(new TariffTier("PEAK", null, new BigDecimal("2.00")),
            new TariffTier("OFF_PEAK", null, new BigDecimal("1.00"))));
    assertEquals(new BigDecimal("7.00"), tou.calculateTimeOfUse(Map.of(
        "PEAK", new BigDecimal("2"), "OFF_PEAK", new BigDecimal("3"))));
  }

  @Test
  void propertyAndParkingFeesUseTheSignedSnapshotAndThirtyDayProration() {
    assertEquals(new BigDecimal("6507.00"), PropertyFeeCalculator.calculate(
        CalculationType.PER_AREA_PER_MONTH, new BigDecimal("120.50"), new BigDecimal("18"),
        null, null, null, LocalDate.of(2027, 1, 1), LocalDate.of(2027, 3, 31)));
    assertEquals(new BigDecimal("400.00"), ParkingRentCalculator.calculate(
        new BigDecimal("800"), LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 15)));
  }

  @Test
  void utilityUsageCanBeBilledOnlyAfterVerification() {
    UtilityUsagePeriod usage = new UtilityUsagePeriod(1, 10, 20, null, 30, 40, "WATER",
        Instant.parse("2027-01-01T00:00:00Z"), Instant.parse("2027-02-01T00:00:00Z"),
        50, 51, new BigDecimal("120"), new BigDecimal("132.5"), BigDecimal.ONE, null,
        60, 2, "{\"readingId\":51}");
    assertEquals(new BigDecimal("12.500000"), usage.billableUsage());
    assertEquals(UtilityUsagePeriodStatus.DRAFT, usage.status());
    usage.calculate();
    usage.verify();
    usage.bill();
    assertEquals(UtilityUsagePeriodStatus.BILLED, usage.status());
    assertThrows(IllegalArgumentException.class, usage::bill);
  }
}
