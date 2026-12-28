package cc.ivera.alop.billing.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cc.ivera.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class BillingServiceTest {

  @Test
  void createsTraceableBillAndIssuesWithOptimisticCas() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:bill_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE bill (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, bill_no VARCHAR(64) NOT NULL, agreement_id BIGINT NOT NULL, customer_id BIGINT NOT NULL, period_start TIMESTAMP NOT NULL, period_end TIMESTAMP NOT NULL, original_amount DECIMAL(18,2) NOT NULL, adjustment_amount DECIMAL(18,2) NOT NULL DEFAULT 0, payable_amount DECIMAL(18,2) NOT NULL, due_date DATE NOT NULL, status VARCHAR(32) NOT NULL, issued_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE bill_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, bill_id BIGINT NOT NULL, charge_type VARCHAR(32) NOT NULL, description VARCHAR(512), quantity DECIMAL(20,6) NOT NULL, unit_price DECIMAL(20,8) NOT NULL, original_amount DECIMAL(18,2) NOT NULL, discount_amount DECIMAL(18,2) NOT NULL DEFAULT 0, final_amount DECIMAL(18,2) NOT NULL, source_rule_id BIGINT NOT NULL, calculation_trace VARCHAR(1024) NOT NULL)");
      st.execute("CREATE TABLE billing_rule (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, charge_type VARCHAR(32) NOT NULL, start_date DATE NOT NULL, end_date DATE NOT NULL, unit_price DECIMAL(20,8) NOT NULL, quantity DECIMAL(20,6) NOT NULL DEFAULT 1, priority INT NOT NULL DEFAULT 100, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE billing_plan (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, plan_version INT NOT NULL, status VARCHAR(32) NOT NULL, generated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE billing_plan_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, billing_plan_id BIGINT NOT NULL, source_rule_id BIGINT NOT NULL, charge_type VARCHAR(32) NOT NULL, period_start TIMESTAMP NOT NULL, period_end TIMESTAMP NOT NULL, due_date DATE NOT NULL, planned_amount DECIMAL(18,2) NOT NULL, calculation_trace VARCHAR(1024) NOT NULL)");
      st.execute("CREATE TABLE utility_usage_period (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, meter_id BIGINT NOT NULL, utility_type VARCHAR(32) NOT NULL, billable_usage DECIMAL(20,6) NOT NULL, tariff_plan_id BIGINT NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE utility_tariff_plan (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, tariff_code VARCHAR(64) NOT NULL, tariff_name VARCHAR(128) NOT NULL, utility_type VARCHAR(32) NOT NULL, pricing_mode VARCHAR(32) NOT NULL, currency CHAR(3) NOT NULL, unit_code VARCHAR(16) NOT NULL, version_no INT NOT NULL, effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP NULL, status VARCHAR(32) NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE utility_tariff_policy_ext (tariff_plan_id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, meter_multiplier_default DECIMAL(12,4) NOT NULL, loss_factor_pct DECIMAL(8,4) NOT NULL, allocation_method VARCHAR(32) NOT NULL, min_charge_amount DECIMAL(18,2) NOT NULL, peak_hours_desc VARCHAR(255), remark VARCHAR(500), version INT NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE utility_tariff_tier (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, tariff_plan_id BIGINT NOT NULL, tier_no INT NOT NULL, threshold_from DECIMAL(20,8) NOT NULL DEFAULT 0, threshold_to DECIMAL(20,8) NULL, time_bucket VARCHAR(32) NULL, unit_price DECIMAL(20,8) NOT NULL)");
      st.execute("INSERT INTO billing_rule VALUES (901, 10, 200, 'PROPERTY_MANAGEMENT_FEE', DATE '2026-12-01', DATE '2026-12-31', 30.00000000, 100.000000, 10, 'ACTIVE')");
      st.execute("INSERT INTO utility_tariff_tier VALUES (801, 10, 701, 1, 0, NULL, 'FLAT', 1.25000000)");
      st.execute("INSERT INTO utility_usage_period VALUES (601, 10, 501, 'ELECTRICITY', 120.000000, 701, 'VERIFIED')");
    }

    BillingService service = new BillingService(ds, new AtomicLong(100L)::incrementAndGet, Clock.systemUTC());
    BillingService.BillRecord bill = service.createDraftBill(
        10L, "BILL-202612-001", 200L, 300L,
        Instant.parse("2026-12-01T00:00:00Z"), Instant.parse("2026-12-31T23:59:59Z"),
        LocalDate.of(2026, 12, 10),
        List.of(new BillingService.BillItemCmd("RENT", "Dec Rent", new BigDecimal("1"), new BigDecimal("10000.00"),
            new BigDecimal("500.00"), 1L, "{\"formula\":\"1*10000-500\"}")));
    assertEquals(new BigDecimal("9500.00"), bill.payableAmount());
    assertThrows(BusinessException.class, () -> service.issueBill(10L, bill.id(), 99));
    service.issueBill(10L, bill.id(), 0);
    assertEquals("ISSUED", service.findBill(10L, bill.id()).orElseThrow().status());

    BillingService.MaterializePlanResult mat = service.materializeBillingRules(10L, 200L, 1, false);
    assertEquals(1, mat.materializedRuleCount());
    assertEquals(new BigDecimal("150.00"), service.previewUtilityCharge(10L, 601L).estimatedAmount());
    assertEquals(new BigDecimal("1500.00"),
        service.previewPropertyManagementFee(10L, 200L, 901L, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 15)).previewAmount());
    assertEquals(1, service.createUtilityTariffPlan(
        10L, "ELEC_FLAT_2027", "ELECTRICITY", "FLAT", "CNY", new BigDecimal("1.15"),
        null, null, Instant.parse("2027-01-01T00:00:00Z"), null).versionNo());

    // Outbox enqueue path: issuing a bill atomically emits billing.bill.issued.v1.
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTs(int scale) { return new java.sql.Timestamp(System.currentTimeMillis()); }'");
      st.execute("CREATE TABLE mq_outbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_type VARCHAR(64) NOT NULL, aggregate_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NOT NULL, event_type VARCHAR(128) NOT NULL, event_version VARCHAR(16) NOT NULL, payload VARCHAR(4096) NOT NULL, status VARCHAR(16) NOT NULL, retry_count INT NOT NULL DEFAULT 0, next_retry_at TIMESTAMP NULL, claim_token VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL, published_at TIMESTAMP NULL)");
    }
    var factory = cc.ivera.alop.framework.common.messaging.InternalEventContext.class.getDeclaredMethod("provider", String.class);
    factory.setAccessible(true);
    var provider = (cc.ivera.alop.framework.common.messaging.InternalEventContext.Provider) factory.invoke(null, "alop-billing");
    BillingService outboxSvc = new BillingService(
        ds, new AtomicLong(2000L)::incrementAndGet, Clock.systemUTC(),
        new cc.ivera.alop.framework.outbox.JdbcOutboxStore(), provider);
    BillingService.BillRecord bill2 = outboxSvc.createDraftBill(
        10L, "BILL-202612-002", 201L, 301L,
        Instant.parse("2026-12-01T00:00:00Z"), Instant.parse("2026-12-31T23:59:59Z"),
        LocalDate.of(2026, 12, 15),
        List.of(new BillingService.BillItemCmd("RENT", "Dec Rent", new BigDecimal("1"), new BigDecimal("8000.00"),
            BigDecimal.ZERO, 0L, "{}")));
    outboxSvc.issueBill(10L, bill2.id(), 0);
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         java.sql.ResultSet rs = st.executeQuery("SELECT event_type, payload FROM mq_outbox WHERE tenant_id = 10")) {
      assertEquals(true, rs.next());
      assertEquals("billing.bill.issued.v1", rs.getString(1));
      String payload = rs.getString(2);
      assertEquals(true, payload.contains("\"billNo\":\"BILL-202612-002\""));
      assertEquals(true, payload.contains("\"chargeType\":\"RENT\""));
      assertEquals(true, payload.contains("\"payableAmount\":\"8000.00\""));
    }

    // Periodic bill generation job: generates due DRAFT bills idempotently via PLAN-<planItemId>
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("INSERT INTO billing_plan VALUES (950, 10, 200, 2, 'ACTIVE', CURRENT_TIMESTAMP)");
      st.execute("INSERT INTO billing_plan_item VALUES (951, 10, 950, 901, 'RENT', TIMESTAMP '2026-12-01 00:00:00', TIMESTAMP '2026-12-31 23:59:59', DATE '2026-12-19', 4500.00, '{\"rule\":901}')");
      st.execute("INSERT INTO billing_plan_item VALUES (952, 10, 950, 901, 'RENT', TIMESTAMP '2027-01-01 00:00:00', TIMESTAMP '2027-01-31 23:59:59', DATE '2027-01-19', 4500.00, '{\"rule\":901}')");
    }
    // Expect 2: the materialized plan item from billing_rule 901 (due Dec 2026) + PLAN-951 (future PLAN-952 skipped)
    assertEquals(2, service.generateDuePeriodicBills(LocalDate.of(2026, 12, 19), 50));
    assertEquals(0, service.generateDuePeriodicBills(LocalDate.of(2026, 12, 19), 50));
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         java.sql.ResultSet rs = st.executeQuery(
             "SELECT status, payable_amount, customer_id FROM bill WHERE tenant_id = 10 AND bill_no = 'PLAN-951'")) {
      assertEquals(true, rs.next());
      assertEquals("DRAFT", rs.getString(1));
      assertEquals(new BigDecimal("4500.00"), rs.getBigDecimal(2));
      assertEquals(300L, rs.getLong(3));
    }
  }
}
