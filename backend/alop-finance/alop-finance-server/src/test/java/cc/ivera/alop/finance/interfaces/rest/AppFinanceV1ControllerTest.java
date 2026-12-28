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
  }
}
