package com.company.alop.agreement.application.sale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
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

class SalePresaleServiceTest {

  private static final Instant NOW = Instant.parse("2026-12-19T12:00:00Z");

  @Test
  void runsFullPresaleFlowWithCasDoubleSellBlockUnknownFilingFiveGateTransferAndSodClawback() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:presale_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    Path root = Path.of("").toAbsolutePath();
    while (!Files.isDirectory(root.resolve("spec/alop-v7.0"))) {
      root = root.getParent();
    }
    String extSql = Files.readString(root.resolve(
        "backend/alop-agreement/alop-agreement-server/src/main/resources/db/extensions/V100__sales_presale_extension.sql"));
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE agreement (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_type VARCHAR(32) NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE agreement_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, end_time TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE audit_log (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, operator_id BIGINT NULL, support_session_id BIGINT NULL, business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, action VARCHAR(128) NOT NULL, before_snapshot JSON NULL, after_snapshot JSON NULL, reason VARCHAR(1024) NULL, ip VARCHAR(64) NULL, device VARCHAR(256) NULL, trace_id VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL)");
      st.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTs(int scale) { return new java.sql.Timestamp(System.currentTimeMillis()); }'");
      st.execute("CREATE TABLE mq_outbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_type VARCHAR(64) NOT NULL, aggregate_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NOT NULL, event_type VARCHAR(128) NOT NULL, event_version VARCHAR(16) NOT NULL, payload VARCHAR(4096) NOT NULL, status VARCHAR(16) NOT NULL, retry_count INT NOT NULL DEFAULT 0, next_retry_at TIMESTAMP NULL, claim_token VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL, published_at TIMESTAMP NULL)");
      for (String stmt : extSql.split(";")) {
        String s = stmt.trim();
        if (!s.isEmpty()) {
          st.execute(s);
        }
      }
      // Seed an active future lease on unit 999 to verify VACANT_DELIVERY conflict block
      st.execute("INSERT INTO agreement VALUES (700, 10, 'LEASE', 'EFFECTIVE')");
      st.execute("INSERT INTO agreement_item VALUES (701, 10, 700, 999, TIMESTAMP '2027-06-01 00:00:00')");
    }

    AtomicLong ids = new AtomicLong(1000L);
    Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    var factory = InternalEventContext.class.getDeclaredMethod("provider", String.class);
    factory.setAccessible(true);
    var provider = (InternalEventContext.Provider) factory.invoke(null, "alop-agreement");
    SalePresaleService svc = new SalePresaleService(
        ds, ids::incrementAndGet, clock, new JdbcAuditLogWriter(ids::incrementAndGet),
        new JdbcOutboxStore(), provider);

    long permitId = svc.createPermit(10L, 50L, "YS-2026-001", "SH-HOUSING",
        new BigDecimal("10000.00"), 100, NOW.minusSeconds(3600), null);
    long escrowId = svc.createEscrowAccount(10L, 50L, permitId, "ICBC", "ICBC Escrow",
        "ENC::account-cipher", "****1234", "ESCROW_KEY", new BigDecimal("50000000.00"), 1L);

    // VACANT_DELIVERY blocked when unit 999 has active future lease
    assertTrue(svc.hasFutureLease(10L, 999L, NOW));
    assertThrows(BusinessException.class, () -> svc.createAndReserveSubscription(
        10L, permitId, 50L, 300L, "VACANT_DELIVERY",
        new BigDecimal("2000000.00"), new BigDecimal("100000.00"), "CONVERTIBLE",
        NOW.plusSeconds(3600), 1L, 2L, 1L,
        List.of(new SalePresaleService.SubscriptionItemCmd(
            999L, new BigDecimal("100.00"), new BigDecimal("20000.00"), new BigDecimal("2000000.00")))));

    // Multi-unit subscription (apartment 101 + parking 202)
    var sub = svc.createAndReserveSubscription(
        10L, permitId, 50L, 300L, "VACANT_DELIVERY",
        new BigDecimal("2000000.00"), new BigDecimal("100000.00"), "CONVERTIBLE",
        NOW.plusSeconds(3600), 1L, 2L, 1L,
        List.of(
            new SalePresaleService.SubscriptionItemCmd(101L, new BigDecimal("90.00"), new BigDecimal("20000.00"), new BigDecimal("1800000.00")),
            new SalePresaleService.SubscriptionItemCmd(202L, new BigDecimal("10.00"), new BigDecimal("20000.00"), new BigDecimal("200000.00"))));

    // Double-sell attempt on unit 101 rejected by sale_inventory_guard CAS
    assertEquals("SALE_UNIT_ALREADY_RESERVED",
        assertThrows(BusinessException.class, () -> svc.createAndReserveSubscription(
            10L, permitId, 50L, 301L, "VACANT_DELIVERY",
            new BigDecimal("1800000.00"), new BigDecimal("100000.00"), "CONVERTIBLE",
            NOW.plusSeconds(3600), 1L, 2L, 1L,
            List.of(new SalePresaleService.SubscriptionItemCmd(
                101L, new BigDecimal("90.00"), new BigDecimal("20000.00"), new BigDecimal("1800000.00"))))).error().code());

    // Confirm deposit -> ACTIVE -> convert & sign contract
    svc.confirmSubscriptionDepositPaid(10L, sub.id(), new BigDecimal("100000.00"), 0);
    var contract = svc.createAndSignContractFromSubscription(
        10L, sub.id(), escrowId, "MORTGAGE", new BigDecimal("0.30"),
        new BigDecimal("800000.00"), LocalDate.of(2027, 12, 31), 1L);
    assertEquals("SIGNED", contract.status());

    // Online filing starts as UNKNOWN on timeout; title transfer blocked
    var filing = svc.submitFiling(10L, contract.id(), "GOV_ADAPTER", true, 1L);
    assertEquals("UNKNOWN", filing.status());
    var area = svc.settleAreaDifference(10L, contract.id(), new BigDecimal("104.50"), "TIERED_3PCT", new BigDecimal("2.0"), 1L);
    assertTrue(area.buyerCanCancel());
    assertEquals(new BigDecimal("60000.00"), area.buyerPayableDiff());

    // Settle all planned milestones (down payment, mortgage, area diff supplement)
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT id, planned_amount, version FROM sale_payment_milestone WHERE status='PLANNED'")) {
      while (rs.next()) {
        svc.markMilestoneSettled(10L, rs.getLong(1), rs.getBigDecimal(2), rs.getInt(3));
      }
    }
    svc.createAndUpdateMortgage(10L, contract.id(), "ICBC", "ICBC", new BigDecimal("1400000.00"), 360, escrowId, "DISBURSED");

    // Still blocked while filing is UNKNOWN
    assertThrows(BusinessException.class, () -> svc.completeTitleTransfer(10L, contract.id(), true, true, "CERT-1", 1L));

    // Confirm filing FILED -> title transfer succeeds and marks inventory SOLD
    svc.confirmFilingResult(10L, filing.id(), 0, "FILED", "GOV-2026-888", 1L);
    long transferId = svc.completeTitleTransfer(10L, contract.id(), true, true, "CERT-1", 1L);
    assertTrue(transferId > 0);

    // Accrue paid commission, apply cancellation, enforce SoD, verify clawback
    svc.accrueCommission(10L, contract.id(), "BROKER_AGENCY", 555L,
        new BigDecimal("2000000.00"), new BigDecimal("0.01"), "SIGNED", "PAID");
    long cancelId = svc.applyCancellation(10L, "CONTRACT", contract.id(), "MUTUAL", 10L,
        new BigDecimal("100000.00"), BigDecimal.ZERO, BigDecimal.ZERO);
    assertThrows(BusinessException.class, () -> svc.approveCancellation(10L, cancelId, 0, 10L));
    svc.approveCancellation(10L, cancelId, 0, 20L);

    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT status FROM sale_commission_record WHERE beneficiary_supplier_id=555")) {
      assertTrue(rs.next());
      assertEquals("CLAWBACK_PENDING", rs.getString(1));
    }
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT COUNT(1) FROM audit_log")) {
      assertTrue(rs.next());
      assertTrue(rs.getLong(1) >= 6);
    }

    // Expired subscription releases inventory guard
    var expSub = svc.createAndReserveSubscription(
        10L, permitId, 50L, 302L, "VACANT_DELIVERY",
        new BigDecimal("1000000.00"), new BigDecimal("50000.00"), "REFUNDABLE",
        NOW.minusSeconds(60), 1L, 2L, 1L,
        List.of(new SalePresaleService.SubscriptionItemCmd(
            303L, new BigDecimal("50.00"), new BigDecimal("20000.00"), new BigDecimal("1000000.00"))));
    assertEquals(1, svc.expireOverdueSubscriptions(50));
    assertFalse(expSub.id() <= 0);

    // Commission markCommissionEligible CAS -> emits sales.commission.eligible.v1
    var accrued = svc.accrueCommission(10L, contract.id(), "DIRECT_CHANNEL", 666L,
        new BigDecimal("2000000.00"), new BigDecimal("0.005"), "TITLE_TRANSFER", "ACCRUED");
    assertThrows(BusinessException.class, () -> svc.markCommissionEligible(10L, accrued.id(), 99, 10L));
    svc.markCommissionEligible(10L, accrued.id(), 0, 10L);

    // Customer-scoped progress query isolates strictly by tenantId + customerUserId
    var buyerProgress = svc.listCustomerSaleProgress(10L, 300L);
    assertEquals(1, buyerProgress.size());
    assertEquals(contract.contractNo(), buyerProgress.get(0).contractNo());
    assertEquals("FILED", buyerProgress.get(0).filingStatus());
    assertEquals("SETTLED", buyerProgress.get(0).areaSettlementStatus());
    assertTrue(svc.listCustomerSaleProgress(10L, 999L).isEmpty());
    assertTrue(svc.listCustomerSaleProgress(20L, 300L).isEmpty());

    // Verify atomic mq_outbox rows emitted for billing, title transfer (2 units), and commission eligible
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      try (ResultSet rs = st.executeQuery(
          "SELECT COUNT(1) FROM mq_outbox WHERE event_type='sales.billing.requested.v1'")) {
        assertTrue(rs.next());
        assertTrue(rs.getLong(1) >= 2L);
      }
      try (ResultSet rs = st.executeQuery(
          "SELECT COUNT(1) FROM mq_outbox WHERE event_type='sales.title.transferred.v1'")) {
        assertTrue(rs.next());
        assertEquals(2L, rs.getLong(1));
      }
      try (ResultSet rs = st.executeQuery(
          "SELECT COUNT(1) FROM mq_outbox WHERE event_type='sales.commission.eligible.v1'")) {
        assertTrue(rs.next());
        assertEquals(1L, rs.getLong(1));
      }
    }

    // UNKNOWN filing and mortgage reconciliation: default unknownOnly() leaves rows intact
    var unknownFiling = svc.submitFiling(10L, contract.id(), "GOV_ADAPTER", true, 1L);
    assertEquals("UNKNOWN", unknownFiling.status());
    assertEquals(0, svc.reconcileUnknownFilings(SaleFilingProviderPort.unknownOnly(), 10));
    assertEquals(1, svc.reconcileUnknownFilings(
        (tid, reqNo) -> new SaleFilingProviderPort.FilingQueryOutcome("FILED", "GOV-RECON-999", "verified"), 10));
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery(
             "SELECT status, gov_filing_no FROM sale_online_filing WHERE id=" + unknownFiling.id())) {
      assertTrue(rs.next());
      assertEquals("FILED", rs.getString(1));
      assertEquals("GOV-RECON-999", rs.getString(2));
    }

    long unknownMortgageId = svc.createAndUpdateMortgage(
        10L, contract.id(), "CCB", "CCB", new BigDecimal("500000.00"), 240, escrowId, "UNKNOWN");
    assertEquals(0, svc.reconcileUnknownMortgages(SaleMortgageQueryPort.unknownOnly(), 10));
    assertEquals(1, svc.reconcileUnknownMortgages(
        (tid, mortgageNo, providerRef) -> new SaleMortgageQueryPort.MortgageQueryOutcome(
            "DISBURSED", new BigDecimal("500000.00"), "BANK-REF-1"), 10));
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery(
             "SELECT status, disbursed_amount, provider_ref FROM sale_mortgage_application WHERE id=" + unknownMortgageId)) {
      assertTrue(rs.next());
      assertEquals("DISBURSED", rs.getString(1));
      assertEquals(new BigDecimal("500000.00"), rs.getBigDecimal(2));
      assertEquals("BANK-REF-1", rs.getString(3));
    }
  }
}
