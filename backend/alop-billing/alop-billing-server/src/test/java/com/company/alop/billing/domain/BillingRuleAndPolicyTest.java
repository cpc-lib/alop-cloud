package com.company.alop.billing.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.billing.api.enums.CalculationType;
import com.company.alop.billing.api.enums.ChargeType;
import com.company.alop.billing.api.enums.TariffPricingMode;
import com.company.alop.billing.domain.billitem.BillItem;
import com.company.alop.billing.domain.billingrule.BillingRule;
import com.company.alop.billing.domain.billingrule.BillingRuleStatus;
import com.company.alop.billing.domain.model.BillingDomainException;
import com.company.alop.billing.domain.policy.ChargeCalculationOrder;
import com.company.alop.billing.domain.policy.ChargeCalculationPipeline;
import com.company.alop.billing.domain.policy.ParkingRentPolicy;
import com.company.alop.billing.domain.policy.PropertyFeePolicy;
import com.company.alop.billing.domain.policy.UtilityChargePolicy;
import com.company.alop.billing.domain.service.BillIdempotencyKey;
import com.company.alop.billing.domain.service.BillingDomainService;
import com.company.alop.billing.domain.tariff.TariffTier;
import com.company.alop.billing.domain.tariff.UtilityTariffPlan;
import com.company.alop.billing.domain.utility.UtilityUsagePeriod;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BillingRuleAndPolicyTest {

  @Test
  void billingRuleEnforcesCycleRangeAndPublishedImmutability() {
    assertThrows(BillingDomainException.class, () -> new BillingRule(
        1L, 10L, 100L, ChargeType.RENT, CalculationType.FIXED_PERIOD, 13,
        new BigDecimal("3000.00"), BigDecimal.ONE, null, 1,
        LocalDate.of(2027, 1, 1), LocalDate.of(2027, 12, 31),
        BillingRuleStatus.DRAFT, 0));

    BillingRule rule = new BillingRule(
        1L, 10L, 100L, ChargeType.PROPERTY_MANAGEMENT_FEE, CalculationType.PER_AREA_PER_MONTH, 3,
        new BigDecimal("18.00"), new BigDecimal("100.00"), new BigDecimal("100.00"), 1,
        LocalDate.of(2027, 1, 1), LocalDate.of(2027, 12, 31),
        BillingRuleStatus.DRAFT, 0);
    rule.assertMutableDraft();
    rule.publish();
    assertEquals(BillingRuleStatus.PUBLISHED, rule.status());
    assertThrows(BillingDomainException.class, rule::assertMutableDraft);

    BillingRule v2 = rule.supersedeWith(
        2L, new BigDecimal("20.00"), new BigDecimal("100.00"), new BigDecimal("100.00"),
        LocalDate.of(2028, 1, 1), LocalDate.of(2028, 12, 31));
    assertEquals(BillingRuleStatus.SUPERSEDED, rule.status());
    assertEquals(2, v2.rateVersion());
    assertEquals(BillingRuleStatus.PUBLISHED, v2.status());
    assertEquals(new BigDecimal("18.00"), rule.unitPrice());
  }

  @Test
  void propertyFeePerAreaRequiresChargeableAreaSnapshot() {
    assertThrows(BillingDomainException.class, () -> new BillingRule(
        1L, 10L, 100L, ChargeType.PROPERTY_MANAGEMENT_FEE, CalculationType.PER_AREA_PER_MONTH, 1,
        new BigDecimal("18.00"), BigDecimal.ONE, null, 1,
        LocalDate.of(2027, 1, 1), LocalDate.of(2027, 12, 31),
        BillingRuleStatus.DRAFT, 0));
  }

  @Test
  void calculationPipelineFollowsFrozenOrderAndEmitsTrace() {
    ChargeCalculationPipeline.Result result = ChargeCalculationPipeline.execute(
        "RENT_PIPELINE",
        new ChargeCalculationPipeline.Input(
            new BigDecimal("1000"),
            new BigDecimal("0.5"),
            new BigDecimal("0.1"),
            new BigDecimal("50"),
            new BigDecimal("20"),
            new BigDecimal("0.06"),
            2));
    // 1000 -> 500 -> 550 -> 500 -> 480 -> 508.80
    assertEquals(new BigDecimal("508.80"), result.finalAmount());
    assertEquals(new BigDecimal("70.00"), result.adjustmentAmount());
    assertEquals(new BigDecimal("28.80"), result.taxAmount());
    assertEquals(List.of(
            ChargeCalculationOrder.BASE,
            ChargeCalculationOrder.PRORATION,
            ChargeCalculationOrder.ESCALATION,
            ChargeCalculationOrder.DISCOUNT,
            ChargeCalculationOrder.WAIVER,
            ChargeCalculationOrder.TAX,
            ChargeCalculationOrder.ROUNDING),
        result.trace().steps().stream().map(s -> s.stage()).toList());
    assertTrue(result.trace().toJson().contains("\"policy\":\"RENT_PIPELINE\""));
  }

  @Test
  void utilityChargePolicyEnforcesVerificationTenantAndTariffVersion() {
    UtilityUsagePeriod draft = new UtilityUsagePeriod(
        1L, 10L, 20L, null, 30L, 40L, "WATER",
        Instant.parse("2027-01-01T00:00:00Z"), Instant.parse("2027-02-01T00:00:00Z"),
        50L, 51L, new BigDecimal("100"), new BigDecimal("112"), BigDecimal.ONE, null,
        60L, 2, "{\"readingId\":51}");
    UtilityTariffPlan v2Plan = new UtilityTariffPlan(
        60L, 10L, "W-STD", TariffPricingMode.TIERED, "CNY", "M3", 2,
        Instant.parse("2027-01-01T00:00:00Z"), null,
        List.of(new TariffTier("T1", new BigDecimal("10"), new BigDecimal("1.00")),
            new TariffTier("T2", null, new BigDecimal("2.00"))));

    // Draft cannot be billed
    assertThrows(BillingDomainException.class, () -> UtilityChargePolicy.calculate(draft, v2Plan, Map.of()));

    draft.calculate();
    draft.verify();

    // Cross-tenant rejected
    UtilityTariffPlan otherTenant = new UtilityTariffPlan(
        60L, 99L, "W-STD", TariffPricingMode.TIERED, "CNY", "M3", 2,
        Instant.parse("2027-01-01T00:00:00Z"), null,
        List.of(new TariffTier("T1", new BigDecimal("10"), new BigDecimal("1.00")),
            new TariffTier("T2", null, new BigDecimal("2.00"))));
    assertThrows(BillingDomainException.class, () -> UtilityChargePolicy.calculate(draft, otherTenant, Map.of()));

    // Version mismatch rejected
    UtilityTariffPlan wrongVersion = new UtilityTariffPlan(
        60L, 10L, "W-STD", TariffPricingMode.TIERED, "CNY", "M3", 1,
        Instant.parse("2027-01-01T00:00:00Z"), null,
        List.of(new TariffTier("T1", new BigDecimal("10"), new BigDecimal("1.00")),
            new TariffTier("T2", null, new BigDecimal("2.00"))));
    assertThrows(BillingDomainException.class, () -> UtilityChargePolicy.calculate(draft, wrongVersion, Map.of()));

    // Valid calculation preserves trace
    UtilityChargePolicy.Result res = UtilityChargePolicy.calculate(draft, v2Plan, Map.of());
    assertEquals(new BigDecimal("14.00"), res.amount());
    assertEquals(2, res.tariffVersion());
    assertTrue(res.trace().toJson().contains("\"tariffVersion\":\"2\""));
  }

  @Test
  void propertyFeeAndParkingPoliciesPreserveAuditSnapshots() {
    PropertyFeePolicy.Result prop = PropertyFeePolicy.calculate(
        CalculationType.PER_AREA_PER_MONTH, new BigDecimal("120.50"), new BigDecimal("18.00"),
        null, null, null, 3, LocalDate.of(2027, 1, 1), LocalDate.of(2027, 3, 31));
    assertEquals(new BigDecimal("6507.00"), prop.amount());
    assertTrue(prop.trace().toJson().contains("\"chargeableAreaSnapshot\":\"120.50\""));
    assertTrue(prop.trace().toJson().contains("\"rateVersion\":\"3\""));

    ParkingRentPolicy.Result parking = ParkingRentPolicy.calculate(
        77L, ParkingRentPolicy.BindingMode.BUNDLED, new BigDecimal("800.00"),
        LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 15));
    assertEquals(new BigDecimal("400.00"), parking.amount());
    assertTrue(parking.trace().toJson().contains("\"bindingMode\":\"BUNDLED\""));
  }

  @Test
  void idempotencyKeyAndDomainServiceProduceTraceableBillItems() {
    BillIdempotencyKey key = new BillIdempotencyKey(
        100L, 2, ChargeType.PROPERTY_MANAGEMENT_FEE,
        LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 31));
    assertEquals("100+2+PROPERTY_MANAGEMENT_FEE+2027-01-01+2027-01-31", key.asKeyString());
    assertEquals("AG100-V2-PROPERTY_MANAGEMENT_FEE-2027-01-01_2027-01-31", key.toBillNo());

    BillingRule rule = new BillingRule(
        11L, 10L, 100L, ChargeType.PROPERTY_MANAGEMENT_FEE, CalculationType.PER_AREA_PER_MONTH, 1,
        new BigDecimal("10.00"), new BigDecimal("50.00"), new BigDecimal("50.00"), 1,
        LocalDate.of(2027, 1, 1), LocalDate.of(2027, 12, 31),
        BillingRuleStatus.PUBLISHED, 1);
    BillingDomainService service = new BillingDomainService();
    BillItem item = service.createParkingRentBillItem(
        99L, 10L, rule.id(), 55L, ParkingRentPolicy.BindingMode.INDEPENDENT,
        new BigDecimal("600.00"), LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 30));
    assertEquals(ChargeType.PARKING_RENT, item.chargeType());
    assertEquals(new BigDecimal("600.00"), item.finalAmount());
    assertTrue(item.calculationTrace().contains("INDEPENDENT"));
  }
}
