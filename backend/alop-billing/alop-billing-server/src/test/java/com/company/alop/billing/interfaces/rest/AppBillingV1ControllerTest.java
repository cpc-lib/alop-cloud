package com.company.alop.billing.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.company.alop.billing.application.service.BillingService;
import com.company.alop.framework.common.tenant.TenantContext;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class AppBillingV1ControllerTest {

  @Test
  void listsMyBillsAndGetsTenantScopedDetail() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:app_bill_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE bill (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, bill_no VARCHAR(64) NOT NULL, agreement_id BIGINT NOT NULL, customer_id BIGINT NOT NULL, period_start TIMESTAMP NOT NULL, period_end TIMESTAMP NOT NULL, original_amount DECIMAL(18,2) NOT NULL, adjustment_amount DECIMAL(18,2) NOT NULL DEFAULT 0, payable_amount DECIMAL(18,2) NOT NULL, due_date DATE NOT NULL, status VARCHAR(32) NOT NULL, issued_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE bill_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, bill_id BIGINT NOT NULL, charge_type VARCHAR(32) NOT NULL, description VARCHAR(512), quantity DECIMAL(20,6) NOT NULL, unit_price DECIMAL(20,8) NOT NULL, original_amount DECIMAL(18,2) NOT NULL, discount_amount DECIMAL(18,2) NOT NULL DEFAULT 0, final_amount DECIMAL(18,2) NOT NULL, source_rule_id BIGINT NOT NULL, calculation_trace VARCHAR(1024) NOT NULL)");
    }

    BillingService service = new BillingService(ds, new AtomicLong(100L)::incrementAndGet, Clock.systemUTC());
    BillingService.BillRecord bill = service.createDraftBill(
        10L, "BILL-APP-01", 200L, 300L,
        Instant.parse("2026-12-01T00:00:00Z"), Instant.parse("2026-12-31T23:59:59Z"),
        LocalDate.of(2026, 12, 10),
        List.of(new BillingService.BillItemCmd("RENT", "Rent", new BigDecimal("1"), new BigDecimal("5000.00"),
            BigDecimal.ZERO, 1L, "{\"formula\":\"1*5000\"}")));

    AppBillingV1Controller controller = new AppBillingV1Controller(service, ds);

    TenantContext t10 = new TenantContext(10L, 100L, 300L);
    TenantContext otherSameTenant = new TenantContext(10L, 101L, 999L);
    TenantContext t20 = new TenantContext(20L, 200L, 301L);
    ResponseEntity<Map<String, Object>> listResp = controller.listMyBills(t10, null, "t1");
    assertEquals(HttpStatus.OK, listResp.getStatusCode());
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items = (List<Map<String, Object>>) listResp.getBody().get("data");
    assertEquals(1, items.size());

    // Same-tenant different customer MUST NOT see another customer's bills
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> otherItems = (List<Map<String, Object>>) controller.listMyBills(otherSameTenant, null, "t1b").getBody().get("data");
    assertEquals(0, otherItems.size());
    assertEquals(HttpStatus.NOT_FOUND, controller.getMyBill(otherSameTenant, bill.id(), "t2b").getStatusCode());

    assertEquals(HttpStatus.OK, controller.getMyBill(t10, bill.id(), "t2").getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, controller.getMyBill(t20, bill.id(), "t3").getStatusCode());
  }
}
