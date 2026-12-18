package com.company.alop.ap.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDate;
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
      st.execute("CREATE TABLE payable (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payable_no VARCHAR(64) NOT NULL, supplier_id BIGINT NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT NOT NULL, currency CHAR(3) NOT NULL, original_amount DECIMAL(18,2) NOT NULL, adjustment_amount DECIMAL(18,2) NOT NULL DEFAULT 0, payable_amount DECIMAL(18,2) NOT NULL, paid_amount DECIMAL(18,2) NOT NULL DEFAULT 0, outstanding_amount DECIMAL(18,2) NOT NULL, due_date DATE NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
    }

    ApPayableService service = new ApPayableService(ds, new AtomicLong(100L)::incrementAndGet, Clock.systemUTC());
    long pid = service.createPayable(10L, "AP-001", 500L, "OWNER_SETTLEMENT", 800L, "CNY", new BigDecimal("5000.00"), LocalDate.of(2026, 12, 20));
    assertThrows(BusinessException.class, () -> service.recordPayout(10L, pid, 0, new BigDecimal("5001.00")));
    service.recordPayout(10L, pid, 0, new BigDecimal("2000.00"));
    assertEquals(new BigDecimal("3000.00"), service.findOutstanding(10L, pid));
    service.recordPayout(10L, pid, 1, new BigDecimal("3000.00"));
    assertEquals(new BigDecimal("0.00"), service.findOutstanding(10L, pid));
  }
}
