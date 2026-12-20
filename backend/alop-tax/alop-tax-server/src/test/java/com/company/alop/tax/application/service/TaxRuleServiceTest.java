package com.company.alop.tax.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class TaxRuleServiceTest {

  @Test
  void resolvesEffectiveDateTaxRateSnapshots() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:tax_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE tax_rule (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, jurisdiction_code VARCHAR(64) NOT NULL, tax_category_code VARCHAR(64) NOT NULL, tax_mode VARCHAR(32) NOT NULL, tax_rate DECIMAL(20,8) NOT NULL, effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP NULL, version_no INT NOT NULL, status VARCHAR(32) NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE audit_log (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, operator_id BIGINT NULL, support_session_id BIGINT NULL, business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, action VARCHAR(128) NOT NULL, before_snapshot VARCHAR(4000) NULL, after_snapshot VARCHAR(4000) NULL, reason VARCHAR(1024) NULL, ip VARCHAR(64) NULL, device VARCHAR(256) NULL, trace_id VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL)");
    }

    AtomicLong ids = new AtomicLong(100L);
    TaxRuleService service = new TaxRuleService(
        ds, ids::incrementAndGet, Clock.systemUTC(),
        new com.company.alop.framework.audit.JdbcAuditLogWriter(ids::incrementAndGet));
    service.publishRule(10L, "CN", "RENT_VAT", "EXCLUSIVE", new BigDecimal("0.05000000"),
        Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-07-01T00:00:00Z"), 1);
    service.publishRule(10L, "CN", "RENT_VAT", "EXCLUSIVE", new BigDecimal("0.09000000"),
        Instant.parse("2026-07-01T00:00:00Z"), null, 2);

    assertEquals(0, new BigDecimal("0.05").compareTo(
        service.resolveEffectiveRate(10L, "CN", "RENT_VAT", Instant.parse("2026-03-15T00:00:00Z")).orElseThrow()));
    assertEquals(0, new BigDecimal("0.09").compareTo(
        service.resolveEffectiveRate(10L, "CN", "RENT_VAT", Instant.parse("2026-12-18T00:00:00Z")).orElseThrow()));

    TaxRuleService.TaxRuleRecord draft = service.createDraftRule(
        10L, "CN", "SERVICE_VAT", "TAX_EXCLUSIVE", new BigDecimal("0.06000000"),
        Instant.parse("2026-01-01T00:00:00Z"), null);
    assertEquals("DRAFT", draft.status());
    TaxRuleService.TaxRuleRecord published = service.publishDraftRule(10L, draft.id(), draft.versionNo());
    assertEquals("ACTIVE", published.status());
    assertEquals(3, service.listRules(10L, null, null).size());
    TaxRuleService.TaxCalculationResult calc = service.calculateTax(
        10L, "CN", "SERVICE_VAT", Instant.parse("2026-12-18T00:00:00Z"),
        new BigDecimal("1000.00"), "CNY", "NET");
    assertEquals(new BigDecimal("60.00"), calc.taxAmount());
    assertEquals(new BigDecimal("1060.00"), calc.grossAmount());
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement();
         var rs = st.executeQuery("SELECT COUNT(*) FROM audit_log WHERE tenant_id = 10 AND business_type = 'TAX_RULE'")) {
      rs.next();
      assertEquals(3, rs.getInt(1));
    }
  }
}
