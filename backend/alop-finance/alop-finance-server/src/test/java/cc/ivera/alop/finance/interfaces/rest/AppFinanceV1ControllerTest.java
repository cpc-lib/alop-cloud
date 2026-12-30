package cc.ivera.alop.finance.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import cc.ivera.alop.finance.application.service.FinanceEnterpriseService;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class AppFinanceV1ControllerTest {

  @Test
  void enforcesCustomerOwnershipIsolationAndExposesTopUpShortfall() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:app_fin_" + UUID.randomUUID().toString().replace("-", "")
        + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("""
          CREATE TABLE security_deposit_account (
            id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL,
            customer_id BIGINT NOT NULL, currency CHAR(3) NOT NULL,
            required_amount DECIMAL(18,2) NOT NULL, received_amount DECIMAL(18,2) NOT NULL DEFAULT 0,
            deducted_amount DECIMAL(18,2) NOT NULL DEFAULT 0, refunded_amount DECIMAL(18,2) NOT NULL DEFAULT 0,
            reserved_refund_amount DECIMAL(18,2) NOT NULL DEFAULT 0, available_balance DECIMAL(18,2) NOT NULL DEFAULT 0,
            status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0,
            created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL
          )
          """);
      st.execute("""
          CREATE TABLE security_deposit_transaction (
            id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, deposit_account_id BIGINT NOT NULL,
            transaction_type VARCHAR(32) NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT,
            amount DECIMAL(18,2) NOT NULL, currency CHAR(3) NOT NULL, occurred_at TIMESTAMP NOT NULL,
            reason VARCHAR(512), idempotency_key VARCHAR(128), created_by BIGINT, created_at TIMESTAMP NOT NULL
          )
          """);
      st.execute("INSERT INTO security_deposit_account VALUES (10, 100, 9901, 1001, 'CNY', 22400.00, 12000.00, 0, 0, 0, 12000.00, 'TOP_UP_REQUIRED', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
      st.execute("INSERT INTO security_deposit_transaction VALUES (101, 100, 10, 'CARRYOVER_IN', 'AGREEMENT', 9801, 12000.00, 'CNY', CURRENT_TIMESTAMP, '续租结转', 'CO-IN-9801-9901', 1001, CURRENT_TIMESTAMP)");
      st.execute("""
          CREATE TABLE receivable (
            id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, receivable_no VARCHAR(64) NOT NULL,
            customer_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, bill_id BIGINT NOT NULL,
            charge_type VARCHAR(32) NOT NULL, due_date DATE NOT NULL,
            original_amount DECIMAL(18,2) NOT NULL, adjustment_amount DECIMAL(18,2) NOT NULL DEFAULT 0,
            receivable_amount DECIMAL(18,2) NOT NULL, allocated_amount DECIMAL(18,2) NOT NULL DEFAULT 0,
            outstanding_amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL,
            version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL
          )
          """);
      st.execute("""
          CREATE TABLE collection_record (
            id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, collection_no VARCHAR(64) NOT NULL,
            customer_id BIGINT NOT NULL, collection_type VARCHAR(32) NOT NULL, source_type VARCHAR(32) NOT NULL,
            source_id BIGINT NOT NULL, currency CHAR(3) NOT NULL, amount DECIMAL(18,2) NOT NULL,
            allocated_amount DECIMAL(18,2) NOT NULL DEFAULT 0, unallocated_amount DECIMAL(18,2) NOT NULL,
            collection_date TIMESTAMP NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0
          )
          """);
      st.execute("""
          CREATE TABLE payment_allocation (
            id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, collection_id BIGINT NOT NULL,
            receivable_id BIGINT NOT NULL, allocation_amount DECIMAL(18,2) NOT NULL, reserved_invoice_amount DECIMAL(18,2) NOT NULL DEFAULT 0, reserved_refund_amount DECIMAL(18,2) NOT NULL DEFAULT 0,
            allocation_type VARCHAR(32) NOT NULL, operator_id BIGINT NULL,
            allocated_at TIMESTAMP NOT NULL, status VARCHAR(32) NOT NULL
          )
          """);
      st.execute("""
          CREATE TABLE allocation_reversal (
            id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, original_allocation_id BIGINT NOT NULL,
            reversal_amount DECIMAL(18,2) NOT NULL, reason VARCHAR(512), operator_id BIGINT, reversed_at TIMESTAMP
          )
          """);
      st.execute("""
          CREATE TABLE invoice_quota_reservation (
            id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, allocation_id BIGINT NOT NULL,
            invoice_application_id BIGINT NOT NULL, reserved_amount DECIMAL(18,2) NOT NULL,
            status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0,
            created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL
          )
          """);
      st.execute("INSERT INTO receivable VALUES (301, 100, 'AR-RENT-01', 1001, 9901, 801, 'RENT', DATE '2026-12-01', 5520.00, 0, 5520.00, 5520.00, 0, 'SETTLED', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
      st.execute("INSERT INTO receivable VALUES (302, 100, 'AR-DEP-TOPUP-9901', 1001, 9901, -9901, 'DEPOSIT_TOP_UP', DATE '2026-12-01', 2000.00, 0, 2000.00, 2000.00, 0, 'SETTLED', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
      st.execute("INSERT INTO collection_record VALUES (401, 100, 'COL-01', 1001, 'ONLINE', 'PAYMENT', 501, 'CNY', 7520.00, 7520.00, 0, CURRENT_TIMESTAMP, 'ALLOCATED', 0)");
      st.execute("INSERT INTO payment_allocation (id, tenant_id, collection_id, receivable_id, allocation_amount, allocation_type, operator_id, allocated_at, status) VALUES (601, 100, 401, 301, 5520.00, 'AUTO', 1001, CURRENT_TIMESTAMP, 'POSTED')");
      st.execute("INSERT INTO payment_allocation (id, tenant_id, collection_id, receivable_id, allocation_amount, allocation_type, operator_id, allocated_at, status) VALUES (602, 100, 401, 302, 2000.00, 'AUTO', 1001, CURRENT_TIMESTAMP, 'POSTED')");
      st.execute("INSERT INTO invoice_quota_reservation VALUES (701, 100, 601, 901, 1000.00, 'RESERVED', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
    }

    FinanceEnterpriseService svc = new FinanceEnterpriseService(
        ds, new AtomicLong(1000L)::incrementAndGet, Clock.fixed(Instant.parse("2026-12-28T03:30:00Z"), ZoneOffset.UTC));
    AppFinanceV1Controller controller = new AppFinanceV1Controller(svc);

    TenantContext owner = new TenantContext(100L, 1L, 1001L);
    TenantContext otherSameTenant = new TenantContext(100L, 2L, 1002L);
    TenantContext otherTenant = new TenantContext(101L, 3L, 1001L);

    var ok = controller.getMyDeposit(owner, 9901L, "t1");
    assertEquals(HttpStatus.OK, ok.getStatusCode());
    assertNotNull(ok.getBody());
    assertEquals(new BigDecimal("10400.00"), ok.getBody().data().shortfallAmount());
    assertEquals("TOP_UP_REQUIRED", ok.getBody().data().status());

    var txOk = controller.listMyDepositTransactions(owner, 9901L, "t2");
    assertEquals(HttpStatus.OK, txOk.getStatusCode());
    assertEquals(1, txOk.getBody().data().items().size());

    // IDOR & cross-tenant isolation
    assertEquals(HttpStatus.NOT_FOUND, controller.getMyDeposit(otherSameTenant, 9901L, "t3").getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, controller.listMyDepositTransactions(otherSameTenant, 9901L, "t4").getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, controller.getMyDeposit(otherTenant, 9901L, "t5").getStatusCode());

    // C-portal invoiceable allocations: excludes DEPOSIT_TOP_UP, subtracts reserved quota (5520 - 1000 = 4520), IDOR isolated
    var invOwn = controller.listMyInvoiceableAllocations(owner, "t6");
    assertEquals(HttpStatus.OK, invOwn.getStatusCode());
    assertEquals(1, invOwn.getBody().data().items().size());
    var item = invOwn.getBody().data().items().get(0);
    assertEquals(601L, item.allocationId());
    assertEquals("AR-RENT-01", item.receivableNo());
    assertEquals(new BigDecimal("4520.00"), item.remainingInvoiceableAmount());
    assertEquals(0, controller.listMyInvoiceableAllocations(otherSameTenant, "t7").getBody().data().items().size());
    assertEquals(0, controller.listMyInvoiceableAllocations(otherTenant, "t8").getBody().data().items().size());
  }
}
