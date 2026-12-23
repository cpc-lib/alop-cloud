package com.company.alop.billing.application.service;

import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.h2.jdbcx.JdbcDataSource;

class BillingServiceInvariantTest {

  @Test
  void rejectsDiscountGreaterThanItemOriginalAmount() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:bill_invariant_" + UUID.randomUUID().toString().replace("-", "")
        + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE bill (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, bill_no VARCHAR(64) NOT NULL, agreement_id BIGINT NOT NULL, customer_id BIGINT NOT NULL, period_start TIMESTAMP NOT NULL, period_end TIMESTAMP NOT NULL, original_amount DECIMAL(18,2) NOT NULL, adjustment_amount DECIMAL(18,2) NOT NULL DEFAULT 0, payable_amount DECIMAL(18,2) NOT NULL, due_date DATE NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE bill_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, bill_id BIGINT NOT NULL, charge_type VARCHAR(32) NOT NULL, description VARCHAR(512), quantity DECIMAL(20,6) NOT NULL, unit_price DECIMAL(20,8) NOT NULL, original_amount DECIMAL(18,2) NOT NULL, discount_amount DECIMAL(18,2) NOT NULL DEFAULT 0, final_amount DECIMAL(18,2) NOT NULL, source_rule_id BIGINT NOT NULL, calculation_trace VARCHAR(1024) NOT NULL)");
    }
    BillingService service = new BillingService(ds, new AtomicLong(100)::incrementAndGet, Clock.systemUTC());

    assertThrows(IllegalArgumentException.class, () -> service.createDraftBill(
        10, "B-OVER-DISCOUNT", 20, 30,
        Instant.parse("2027-01-01T00:00:00Z"), Instant.parse("2027-02-01T00:00:00Z"),
        LocalDate.of(2027, 1, 10),
        List.of(new BillingService.BillItemCmd("RENT", "rent", BigDecimal.ONE,
            new BigDecimal("100.00"), new BigDecimal("100.01"), 1, "{}"))));
  }
}
