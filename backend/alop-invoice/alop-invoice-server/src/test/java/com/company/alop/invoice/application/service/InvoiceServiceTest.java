package com.company.alop.invoice.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class InvoiceServiceTest {

  @Test
  void issuesBlueInvoiceAndRedFlushesWithOptimisticCas() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:inv_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE invoice_application (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, application_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, invoice_type VARCHAR(32) NOT NULL, title VARCHAR(256) NOT NULL, requested_amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE invoice (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, invoice_no VARCHAR(128) NOT NULL, application_id BIGINT NOT NULL, provider VARCHAR(32) NOT NULL, invoice_type VARCHAR(32) NOT NULL, blue_or_red VARCHAR(8) NOT NULL, amount DECIMAL(18,2) NOT NULL, tax_amount DECIMAL(18,2) NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, issued_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE invoice_relation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, source_invoice_id BIGINT NOT NULL, target_invoice_id BIGINT NOT NULL, relation_type VARCHAR(32) NOT NULL)");
    }

    InvoiceService service = new InvoiceService(ds, new AtomicLong(100L)::incrementAndGet, Clock.systemUTC());
    long appId = service.createApplication(10L, "INVAPP-1", 300L, "VAT_SPECIAL", "Acme Corp", new BigDecimal("9500.00"));
    long invId = service.issueBlueInvoice(10L, appId, 0, "INV-001", "BAIWANG", "VAT_SPECIAL", new BigDecimal("9500.00"), new BigDecimal("570.00"));
    assertEquals("ISSUED", service.findInvoiceStatus(10L, invId));
    assertThrows(BusinessException.class, () -> service.redFlushInvoice(10L, invId, 99, "INV-RED-001"));
    service.redFlushInvoice(10L, invId, 0, "INV-RED-001");
    assertEquals("RED_FLUSHED", service.findInvoiceStatus(10L, invId));
  }
}
