package com.company.alop.ap.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class ApPayableServiceTest {

  @Test
  void preventsOverPayoutAndSupportsPartialPayout() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:ap_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE supplier (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, supplier_no VARCHAR(64) NOT NULL, supplier_name VARCHAR(256) NOT NULL, supplier_type VARCHAR(32) NOT NULL, tax_no VARCHAR(128), bank_name VARCHAR(256), bank_account_ciphertext VARCHAR(512), status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE payable (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payable_no VARCHAR(64) NOT NULL, supplier_id BIGINT NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT NOT NULL, currency CHAR(3) NOT NULL, original_amount DECIMAL(18,2) NOT NULL, adjustment_amount DECIMAL(18,2) NOT NULL DEFAULT 0, payable_amount DECIMAL(18,2) NOT NULL, paid_amount DECIMAL(18,2) NOT NULL DEFAULT 0, outstanding_amount DECIMAL(18,2) NOT NULL, due_date DATE NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE payment_request (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, request_no VARCHAR(64) NOT NULL, supplier_id BIGINT NOT NULL, currency CHAR(3) NOT NULL, requested_amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE payment_request_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payment_request_id BIGINT NOT NULL, payable_id BIGINT NOT NULL, amount DECIMAL(18,2) NOT NULL)");
      st.execute("CREATE TABLE audit_log (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, operator_id BIGINT NULL, support_session_id BIGINT NULL, business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, action VARCHAR(128) NOT NULL, before_snapshot VARCHAR(4000) NULL, after_snapshot VARCHAR(4000) NULL, reason VARCHAR(1024) NULL, ip VARCHAR(64) NULL, device VARCHAR(256) NULL, trace_id VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL)");
    }

    AtomicLong ids = new AtomicLong(100L);
    ApPayableService service = new ApPayableService(
        ds, ids::incrementAndGet, Clock.systemUTC(),
        new com.company.alop.framework.audit.JdbcAuditLogWriter(ids::incrementAndGet));
    ApPayableService.SupplierView sup = service.createSupplier(10L, null, "CleanCo", "VENDOR", "TAX-1", "BOC", "tok_123");
    assertEquals(1, service.listSuppliers(10L).size());

    long pid = service.createPayable(10L, "AP-001", sup.id(), "OWNER_SETTLEMENT", 800L, "CNY", new BigDecimal("5000.00"), LocalDate.of(2026, 12, 20));
    assertEquals(1, service.listPayables(10L, sup.id(), "OPEN").size());
    assertThrows(BusinessException.class, () -> service.recordPayout(10L, pid, 0, new BigDecimal("5001.00")));
    service.recordPayout(10L, pid, 0, new BigDecimal("2000.00"));
    assertEquals(new BigDecimal("3000.00"), service.findOutstanding(10L, pid));

    ApPayableService.PaymentRequestView req = service.createPaymentRequest(
        10L, "CNY", List.of(new ApPayableService.PaymentRequestItemCmd(pid, new BigDecimal("3000.00"))));
    assertEquals("SUCCESS", service.executePaymentRequest(10L, req.id()).status());
    assertEquals(new BigDecimal("0.00"), service.findOutstanding(10L, pid));

    // Reconcile UNKNOWN payout request (default unknownOnly leaves row intact)
    long pid2 = service.createPayable(10L, "AP-002", sup.id(), "SALE_COMMISSION", 801L, "CNY", new BigDecimal("1000.00"), LocalDate.of(2026, 12, 25));
    var req2 = service.createPaymentRequest(
        10L, "CNY", List.of(new ApPayableService.PaymentRequestItemCmd(pid2, new BigDecimal("1000.00"))));
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("UPDATE payment_request SET status = 'UNKNOWN' WHERE id = " + req2.id());
    }
    assertEquals(0, service.reconcileUnknownPayouts(ApPayoutQueryPort.unknownOnly(), 10));
    assertEquals(1, service.reconcileUnknownPayouts(
        (tid, reqNo) -> new ApPayoutQueryPort.PayoutQueryOutcome("EXECUTED", "BANK-99"), 10));
    assertEquals(new BigDecimal("0.00"), service.findOutstanding(10L, pid2));
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement();
         var rs = st.executeQuery("SELECT COUNT(*) FROM audit_log WHERE tenant_id = 10")) {
      rs.next();
      assertEquals(3, rs.getInt(1));
    }
  }
}
