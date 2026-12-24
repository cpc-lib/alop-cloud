package com.company.alop.billing.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.billing.api.enums.BillStatus;
import com.company.alop.billing.api.enums.BillingPlanStatus;
import com.company.alop.billing.api.enums.CalculationType;
import com.company.alop.billing.api.enums.ChargeType;
import com.company.alop.billing.api.enums.TariffPricingMode;
import com.company.alop.billing.api.enums.UtilityUsagePeriodStatus;
import com.company.alop.billing.domain.bill.Bill;
import com.company.alop.billing.domain.billitem.BillItem;
import com.company.alop.billing.domain.billingplan.BillingPlan;
import com.company.alop.billing.domain.billingrule.BillingRule;
import com.company.alop.billing.domain.billingrule.BillingRuleStatus;
import com.company.alop.billing.domain.event.BillCancelledDomainEvent;
import com.company.alop.billing.domain.event.BillIssuedDomainEvent;
import com.company.alop.billing.domain.event.PropertyManagementFeeBilledDomainEvent;
import com.company.alop.billing.domain.event.UtilityUsageCalculatedDomainEvent;
import com.company.alop.billing.domain.event.UtilityUsageCorrectedDomainEvent;
import com.company.alop.billing.domain.tariff.TariffTier;
import com.company.alop.billing.domain.tariff.UtilityTariffPlan;
import com.company.alop.billing.domain.utility.UtilityUsagePeriod;
import com.company.alop.billing.infrastructure.mq.BillingEventEnvelope;
import com.company.alop.billing.infrastructure.persistence.converter.BillPersistenceConverter;
import com.company.alop.billing.infrastructure.persistence.converter.BillingPlanPersistenceConverter;
import com.company.alop.billing.infrastructure.persistence.converter.UtilityPersistenceConverter;
import com.company.alop.billing.infrastructure.persistence.entity.BillEntity;
import com.company.alop.billing.infrastructure.persistence.entity.BillItemEntity;
import com.company.alop.billing.infrastructure.persistence.entity.BillingPlanEntity;
import com.company.alop.billing.infrastructure.persistence.entity.BillingRuleEntity;
import com.company.alop.billing.infrastructure.persistence.entity.UtilityTariffPlanEntity;
import com.company.alop.billing.infrastructure.persistence.entity.UtilityUsagePeriodEntity;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class BillingPersistenceConverterAndEnvelopeTest {

  @Test
  void billAndPlanConvertersRoundTripDomainState() {
    Bill bill = new Bill(
        1L, 10L, "B-100", 20L, 30L,
        Instant.parse("2027-01-01T00:00:00Z"), Instant.parse("2027-02-01T00:00:00Z"),
        LocalDate.of(2027, 1, 10));
    BillItem item = new BillItem(
        2L, 10L, ChargeType.RENT, "Rent", BigDecimal.ONE, new BigDecimal("3000.00"),
        BigDecimal.ZERO, 9L, "{\"rule\":9}");
    bill.addItem(item);
    bill.issue();

    BillEntity billEntity = BillPersistenceConverter.toEntity(bill);
    BillItemEntity itemEntity = BillPersistenceConverter.toItemEntity(bill.id(), item);
    Bill restored = BillPersistenceConverter.toDomain(billEntity, List.of(itemEntity));
    assertEquals(BillStatus.ISSUED, restored.status());
    assertEquals(new BigDecimal("3000.00"), restored.payableAmount());
    assertEquals(1, restored.items().size());

    BillingPlan plan = new BillingPlan(5L, 10L, 20L, 3);
    plan.activate();
    plan.complete();
    BillingPlanEntity planEntity = BillingPlanPersistenceConverter.toEntity(plan, Instant.parse("2027-01-01T00:00:00Z"));
    assertEquals(BillingPlanStatus.COMPLETED, BillingPlanPersistenceConverter.toDomain(planEntity).status());

    BillingRule rule = new BillingRule(
        8L, 10L, 20L, ChargeType.PROPERTY_MANAGEMENT_FEE, CalculationType.PER_AREA_PER_MONTH, 1,
        new BigDecimal("12.00"), new BigDecimal("80.00"), new BigDecimal("80.00"), 1,
        LocalDate.of(2027, 1, 1), LocalDate.of(2027, 12, 31), BillingRuleStatus.PUBLISHED, 1);
    BillingRuleEntity ruleEntity = BillingPlanPersistenceConverter.toRuleEntity(rule);
    BillingRule restoredRule = BillingPlanPersistenceConverter.toDomainRule(ruleEntity);
    assertEquals(rule.chargeableAreaSnapshot(), restoredRule.chargeableAreaSnapshot());
    assertEquals(rule.status(), restoredRule.status());
  }

  @Test
  void utilityConvertersRoundTripTariffAndUsagePeriod() {
    UtilityTariffPlan tariff = new UtilityTariffPlan(
        60L, 10L, "E-STD", TariffPricingMode.FLAT, "CNY", "KWH", 1,
        Instant.parse("2027-01-01T00:00:00Z"), null,
        List.of(new TariffTier("FLAT", null, new BigDecimal("0.85"))));
    UtilityTariffPlanEntity entity = UtilityPersistenceConverter.toEntity(tariff, "ELECTRICITY", "ACTIVE");
    UtilityTariffPlan restoredTariff = UtilityPersistenceConverter.toDomain(entity, tariff.tiers());
    assertEquals("E-STD", restoredTariff.tariffCode());
    assertEquals(TariffPricingMode.FLAT, restoredTariff.pricingMode());

    UtilityUsagePeriod usage = new UtilityUsagePeriod(
        70L, 10L, 20L, null, 30L, 40L, "ELECTRICITY",
        Instant.parse("2027-01-01T00:00:00Z"), Instant.parse("2027-02-01T00:00:00Z"),
        50L, 51L, new BigDecimal("100"), new BigDecimal("150"), BigDecimal.ONE, null,
        60L, 1, "{\"reading\":51}");
    usage.calculate();
    usage.verify();
    UtilityUsagePeriodEntity usageEntity = UtilityPersistenceConverter.toUsageEntity(usage);
    UtilityUsagePeriod restoredUsage = UtilityPersistenceConverter.toDomainUsage(usageEntity);
    assertEquals(UtilityUsagePeriodStatus.VERIFIED, restoredUsage.status());
    assertEquals(new BigDecimal("50.000000"), restoredUsage.billableUsage());
  }

  @Test
  void eventEnvelopeFormatsAllDomainEventsWithEscaping() {
    Instant now = Instant.parse("2027-01-01T00:00:00Z");
    assertTrue(BillingEventEnvelope.toJson(new BillIssuedDomainEvent(
        "e1", 10L, 1L, 1L, "B-1", 2L, 3L, "RENT",
        LocalDate.of(2027, 1, 10), new BigDecimal("100.00"), "CNY", now), "t1")
        .contains("\"eventType\":\"billing.bill.issued.v1\""));

    assertTrue(BillingEventEnvelope.toJson(new BillCancelledDomainEvent(
        "e2", 10L, 1L, 2L, "B-1", "void \"manual\"", now), "t2")
        .contains("void \\\"manual\\\""));

    assertTrue(BillingEventEnvelope.toJson(new UtilityUsageCalculatedDomainEvent(
        "e3", 10L, 70L, 1L, 40L, "WATER", new BigDecimal("12.5"), 60L, 1, now), "t3")
        .contains("\"eventType\":\"billing.utility-usage.calculated.v1\""));

    assertTrue(BillingEventEnvelope.toJson(new UtilityUsageCorrectedDomainEvent(
        "e4", 10L, 1L, 3L, 70L, 71L, new BigDecimal("-2.5"), "re-read", now), "t4")
        .contains("\"eventType\":\"billing.utility-usage.corrected.v1\""));

    assertTrue(BillingEventEnvelope.toJson(new PropertyManagementFeeBilledDomainEvent(
        "e5", 10L, 1L, 1L, "B-2", new BigDecimal("120.00"), 2, new BigDecimal("1440.00"), "CNY", now), "t5")
        .contains("\"eventType\":\"billing.property-fee.billed.v1\""));
  }
}
