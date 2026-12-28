package cc.ivera.alop.billing.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class RentAndUtilityRuleServiceTest {

  private static JdbcDataSource initDb() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:rent_utility_rules_" + UUID.randomUUID().toString().replace("-", "")
        + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("""
          CREATE TABLE rent_pricing_rule (
            id BIGINT PRIMARY KEY,
            tenant_id BIGINT NOT NULL,
            rule_code VARCHAR(64) NOT NULL,
            rule_name VARCHAR(128) NOT NULL,
            charge_mode VARCHAR(32) NOT NULL,
            unit_price DECIMAL(20,6) NOT NULL,
            currency CHAR(3) NOT NULL DEFAULT 'CNY',
            payment_cycle VARCHAR(24) NOT NULL DEFAULT 'MONTHLY',
            free_rent_days INT NOT NULL DEFAULT 0,
            escalation_rate_pct DECIMAL(8,4) NOT NULL DEFAULT 0.0000,
            escalation_interval_months INT NOT NULL DEFAULT 12,
            late_fee_daily_rate_pct DECIMAL(8,4) NOT NULL DEFAULT 0.0000,
            grace_days INT NOT NULL DEFAULT 0,
            rounding_mode VARCHAR(16) NOT NULL DEFAULT 'HALF_UP',
            status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',
            effective_from DATE NOT NULL,
            effective_to DATE,
            remark VARCHAR(500),
            version INT NOT NULL DEFAULT 0,
            created_at TIMESTAMP NOT NULL,
            updated_at TIMESTAMP NOT NULL,
            UNIQUE (tenant_id, rule_code)
          )
          """);
      st.execute("""
          CREATE TABLE utility_tariff_plan (
            id BIGINT PRIMARY KEY,
            tenant_id BIGINT NOT NULL,
            tariff_code VARCHAR(64) NOT NULL,
            tariff_name VARCHAR(128) NOT NULL,
            utility_type VARCHAR(32) NOT NULL,
            pricing_mode VARCHAR(32) NOT NULL,
            currency CHAR(3) NOT NULL,
            unit_code VARCHAR(16) NOT NULL,
            version_no INT NOT NULL,
            effective_from TIMESTAMP NOT NULL,
            effective_to TIMESTAMP,
            status VARCHAR(32) NOT NULL,
            created_at TIMESTAMP NOT NULL,
            updated_at TIMESTAMP NOT NULL,
            UNIQUE (tenant_id, tariff_code, version_no)
          )
          """);
      st.execute("""
          CREATE TABLE utility_tariff_tier (
            id BIGINT PRIMARY KEY,
            tenant_id BIGINT NOT NULL,
            tariff_plan_id BIGINT NOT NULL,
            tier_no INT NOT NULL,
            threshold_from DECIMAL(20,8) NOT NULL DEFAULT 0,
            threshold_to DECIMAL(20,8),
            time_bucket VARCHAR(32),
            unit_price DECIMAL(20,8) NOT NULL
          )
          """);
      st.execute("""
          CREATE TABLE utility_tariff_policy_ext (
            tariff_plan_id BIGINT PRIMARY KEY,
            tenant_id BIGINT NOT NULL,
            meter_multiplier_default DECIMAL(12,4) NOT NULL DEFAULT 1.0000,
            loss_factor_pct DECIMAL(8,4) NOT NULL DEFAULT 0.0000,
            allocation_method VARCHAR(32) NOT NULL DEFAULT 'DIRECT',
            min_charge_amount DECIMAL(18,2) NOT NULL DEFAULT 0.00,
            peak_hours_desc VARCHAR(255),
            remark VARCHAR(500),
            version INT NOT NULL DEFAULT 0,
            updated_at TIMESTAMP NOT NULL
          )
          """);
    }
    return ds;
  }

  private static RentAndUtilityRuleService newService(JdbcDataSource ds) {
    AtomicLong ids = new AtomicLong(1000L);
    Clock clock = Clock.fixed(Instant.parse("2026-12-28T02:00:00Z"), ZoneOffset.UTC);
    return new RentAndUtilityRuleService(ds, ids::incrementAndGet, clock);
  }

  @Test
  void rentRuleCrudCasAndTenantIsolation() throws Exception {
    RentAndUtilityRuleService svc = newService(initDb());
    var created = svc.createRentRule(100L, new RentAndUtilityRuleService.CreateRentRuleCmd(
        "RENT-APT-STD", "长租公寓标准月付", "FIXED_MONTHLY", new BigDecimal("5200.00"),
        "CNY", "MONTHLY", 15, new BigDecimal("5.00"), 12, new BigDecimal("0.05"), 3,
        "HALF_UP", LocalDate.of(2027, 1, 1), null, "标准住宅递增模板"));
    assertEquals("ACTIVE", created.status());
    assertEquals(0, created.version());

    // Tenant isolation
    assertEquals(1, svc.listRentRules(100L, null).size());
    assertEquals(0, svc.listRentRules(101L, null).size());

    // Duplicate rule code rejected with 409
    BusinessException dup = assertThrows(BusinessException.class, () ->
        svc.createRentRule(100L, new RentAndUtilityRuleService.CreateRentRuleCmd(
            "rent-apt-std", "Duplicate", "FIXED_MONTHLY", new BigDecimal("1000"),
            "CNY", "MONTHLY", 0, BigDecimal.ZERO, 12, BigDecimal.ZERO, 0,
            "HALF_UP", LocalDate.of(2027, 1, 1), null, null)));
    assertEquals(409, dup.error().httpStatus());

    // Optimistic CAS toggle
    var disabled = svc.updateRentRuleStatus(100L, created.id(), "INACTIVE", 0);
    assertEquals("INACTIVE", disabled.status());
    assertEquals(1, disabled.version());

    BusinessException stale = assertThrows(BusinessException.class, () ->
        svc.updateRentRuleStatus(100L, created.id(), "ACTIVE", 0));
    assertEquals(409, stale.error().httpStatus());
  }

  @Test
  void rentScheduleSimulatesEscalationFreeDaysAndLateFeeGrace() throws Exception {
    RentAndUtilityRuleService svc = newService(initDb());
    var rule = svc.createRentRule(100L, new RentAndUtilityRuleService.CreateRentRuleCmd(
        "RENT-OFFICE-Q", "商办按面积季付递增", "UNIT_AREA_MONTHLY", new BigDecimal("120.00"),
        "CNY", "QUARTERLY", 30, new BigDecimal("5.00"), 12, new BigDecimal("0.05"), 5,
        "HALF_UP", LocalDate.of(2027, 1, 1), null, null));

    // 24 months: 8 quarters. Area 100 sqm => base monthly = 12,000, quarter gross = 36,000.
    // Year 1 quarters (1-4): 36,000 each; Period 1 gets 30 free days => 12,000 discount => 24,000 payable.
    // Year 2 quarters (5-8): 36,000 * 1.05 = 37,800 each.
    // Overdue 10 days with 5 grace days => 5 chargeable days * 0.05% * 24,000 = 60.00.
    var sim = svc.simulateRentSchedule(100L, new RentAndUtilityRuleService.SimulateRentScheduleCmd(
        rule.id(), null, null, new BigDecimal("100"), null, null, null, null, null, null, null,
        LocalDate.of(2027, 1, 1), LocalDate.of(2028, 12, 31), 10));

    assertEquals(8, sim.periodCount());
    assertEquals(new BigDecimal("12000.00"), sim.baseMonthlyRent());
    assertEquals(new BigDecimal("24000.00"), sim.periods().get(0).payableAmount());
    assertEquals(new BigDecimal("36000.00"), sim.periods().get(1).payableAmount());
    assertEquals(1, sim.periods().get(4).escalationStep());
    assertEquals(new BigDecimal("37800.00"), sim.periods().get(4).payableAmount());
    assertEquals(new BigDecimal("295200.00"), sim.totalGrossAmount());
    assertEquals(new BigDecimal("12000.00"), sim.totalFreeRentDiscount());
    assertEquals(new BigDecimal("283200.00"), sim.totalPayableAmount());
    assertEquals(5, sim.chargeableOverdueDays());
    assertEquals(new BigDecimal("60.00"), sim.estimatedLateFee());
  }

  @Test
  void utilityTariffPlansVersionIncrementSimulateTieredTouAndNegativeDeltaRejected() throws Exception {
    RentAndUtilityRuleService svc = newService(initDb());

    // 1. Tiered water plan with 5% loss factor & ¥20 min charge
    var waterV1 = svc.createTariffPlanWithPolicy(100L, new RentAndUtilityRuleService.CreateTariffPolicyCmd(
        "WATER-RES-TIER", "居民阶梯水价", "WATER", "TIERED", "CNY", null,
        List.of(
            new BillingService.TariffTierCmd("T1", new BigDecimal("10"), new BigDecimal("4.00")),
            new BillingService.TariffTierCmd("T2", new BigDecimal("20"), new BigDecimal("6.00")),
            new BillingService.TariffTierCmd("T3", null, new BigDecimal("8.00"))),
        null, null, null,
        BigDecimal.ONE, new BigDecimal("5.00"), "DIRECT", new BigDecimal("20.00"), null, "含二次供水损耗"));
    assertEquals(1, waterV1.versionNo());
    assertEquals("居民阶梯水价", waterV1.tariffName());
    assertEquals("M3", waterV1.unitCode());

    // Next version of same tariffCode increments versionNo
    var waterV2 = svc.createTariffPlanWithPolicy(100L, new RentAndUtilityRuleService.CreateTariffPolicyCmd(
        "WATER-RES-TIER", "居民阶梯水价 V2", "WATER", "TIERED", "CNY", null,
        List.of(
            new BillingService.TariffTierCmd("T1", new BigDecimal("15"), new BigDecimal("4.50")),
            new BillingService.TariffTierCmd("T2", null, new BigDecimal("7.00"))),
        null, null, null,
        BigDecimal.ONE, BigDecimal.ZERO, "DIRECT", BigDecimal.ZERO, null, null));
    assertEquals(2, waterV2.versionNo());

    // Simulate V1: reading 100 -> 120 = 20 raw * 1.05 = 21 billable => 10*4 + 10*6 + 1*8 = 108.00
    var waterSim = svc.simulateUtilityCharge(100L, new RentAndUtilityRuleService.SimulateUtilityCmd(
        waterV1.id(), null, null, null, null, null,
        new BigDecimal("100"), new BigDecimal("120"), null, null, null, null, null, null, null));
    assertEquals(new BigDecimal("20.0000"), waterSim.rawUsage());
    assertEquals(new BigDecimal("21.0000"), waterSim.billableUsage());
    assertEquals(new BigDecimal("108.00"), waterSim.totalAmount());
    assertEquals(3, waterSim.traceItems().size());
    assertTrue(waterSim.calculationTraceJson().contains("\"total\":\"108.00\""));

    // Min charge floor applies when usage is tiny (1 m3 => 1.05 * 4 = 4.20 < 20.00)
    var minSim = svc.simulateUtilityCharge(100L, new RentAndUtilityRuleService.SimulateUtilityCmd(
        waterV1.id(), null, null, null, null, null,
        new BigDecimal("10"), new BigDecimal("11"), null, null, null, null, null, null, null));
    assertTrue(minSim.minChargeApplied());
    assertEquals(new BigDecimal("20.00"), minSim.totalAmount());

    // Negative meter delta rejected
    BusinessException neg = assertThrows(BusinessException.class, () ->
        svc.simulateUtilityCharge(100L, new RentAndUtilityRuleService.SimulateUtilityCmd(
            waterV1.id(), null, null, null, null, null,
            new BigDecimal("50"), new BigDecimal("40"), null, null, null, null, null, null, null)));
    assertEquals("INVALID_METER_READING", neg.error().code());

    // 2. Time-of-use commercial electricity with multiplier 2
    var tou = svc.createTariffPlanWithPolicy(100L, new RentAndUtilityRuleService.CreateTariffPolicyCmd(
        "ELEC-COM-TOU", "商办峰平谷电价", "ELECTRICITY", "TIME_OF_USE", "CNY", null, null,
        List.of(
            new BillingService.TouRateCmd("PEAK", new BigDecimal("1.20")),
            new BillingService.TouRateCmd("FLAT", new BigDecimal("0.80")),
            new BillingService.TouRateCmd("VALLEY", new BigDecimal("0.40"))),
        null, null, new BigDecimal("2.0"), BigDecimal.ZERO, "DIRECT", BigDecimal.ZERO,
        "峰 08:00-11:00,18:00-21:00；谷 22:00-06:00", null));
    // (10*1.20 + 20*0.80 + 30*0.40) * 2 = (12 + 16 + 12) * 2 = 80.00
    var touSim = svc.simulateUtilityCharge(100L, new RentAndUtilityRuleService.SimulateUtilityCmd(
        tou.id(), null, null, null, null, null,
        null, null, null, null, null, null,
        new BigDecimal("10"), new BigDecimal("20"), new BigDecimal("30")));
    assertEquals(new BigDecimal("120.0000"), touSim.billableUsage());
    assertEquals(new BigDecimal("80.00"), touSim.totalAmount());
    assertEquals(3, touSim.traceItems().size());

    // Status CAS toggle
    var inactive = svc.updateTariffPlanStatus(100L, waterV1.id(), "INACTIVE", "ACTIVE");
    assertEquals("INACTIVE", inactive.status());
    BusinessException conflict = assertThrows(BusinessException.class, () ->
        svc.updateTariffPlanStatus(100L, waterV1.id(), "INACTIVE", "ACTIVE"));
    assertEquals(409, conflict.error().httpStatus());
  }
}
