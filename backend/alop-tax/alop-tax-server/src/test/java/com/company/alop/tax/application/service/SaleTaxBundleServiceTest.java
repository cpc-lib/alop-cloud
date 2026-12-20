package com.company.alop.tax.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.company.alop.framework.common.error.BusinessException;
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

class SaleTaxBundleServiceTest {

  private static final Instant NOW = Instant.parse("2026-12-19T12:00:00Z");

  @Test
  void computesDifferentiatedSaleVsLeaseTaxesAndFailsClosedWhenRulesMissing() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:tax_sale_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE tax_rule (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, jurisdiction_code VARCHAR(64) NOT NULL, tax_category_code VARCHAR(64) NOT NULL, tax_mode VARCHAR(32) NOT NULL, tax_rate DECIMAL(20,8) NOT NULL, effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP NULL, version_no INT NOT NULL, status VARCHAR(32) NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE tax_tier_bracket (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, jurisdiction_code VARCHAR(64) NOT NULL, tax_type VARCHAR(32) NOT NULL, property_type VARCHAR(32) NOT NULL, buyer_home_ordinal VARCHAR(32) NOT NULL, area_min_exclusive DECIMAL(12,2) NOT NULL, area_max_inclusive DECIMAL(12,2) NULL, tax_rate DECIMAL(20,8) NOT NULL, effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP NULL, version_no INT NOT NULL, status VARCHAR(32) NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
    }

    AtomicLong ids = new AtomicLong(100L);
    Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    TaxRuleService ruleService = new TaxRuleService(ds, ids::incrementAndGet, clock);
    SaleTaxBundleService saleTax = new SaleTaxBundleService(ds, ids::incrementAndGet, clock);

    // Fail-closed 409 when rules are missing (never silently returns 0)
    BusinessException missing = assertThrows(BusinessException.class, () -> saleTax.calculateSaleBundle(10L,
        new SaleTaxBundleService.SaleTaxBundleRequest(
            "CN-SH", "SALE_FIRST_HAND", "GENERAL_DEDUCTIBLE", "RESIDENTIAL", "FIRST_HOME",
            new BigDecimal("100.00"), new BigDecimal("2180000.00"), new BigDecimal("1090000.00"),
            "CNY", NOW, false)));
    assertEquals("TAX_RULE_NOT_FOUND", missing.error().code());
    assertEquals(409, missing.error().httpStatus());

    Instant from = NOW.minusSeconds(3600);
    ruleService.publishRule(0L, "CN-SH", "VAT_SALE_GENERAL", "TAX_INCLUSIVE", new BigDecimal("0.09"), from, null, 1);
    ruleService.publishRule(0L, "CN-SH", "VAT_SALE_SIMPLE", "TAX_INCLUSIVE", new BigDecimal("0.09"), from, null, 1);
    ruleService.publishRule(0L, "CN-SH", "STAMP_DUTY_SALE_RESIDENTIAL", "NON_TAXABLE", BigDecimal.ZERO, from, null, 1);
    ruleService.publishRule(0L, "CN-SH", "VAT_LEASE", "TAX_INCLUSIVE", new BigDecimal("0.09"), from, null, 1);
    ruleService.publishRule(0L, "CN-SH", "STAMP_DUTY_LEASE", "TAX_EXCLUSIVE", new BigDecimal("0.001"), from, null, 1);
    saleTax.publishTierBracket(0L, "CN-SH", "DEED_TAX", "RESIDENTIAL", "FIRST_HOME",
        BigDecimal.ZERO, new BigDecimal("140.00"), new BigDecimal("0.01"), from, null, 1);
    saleTax.publishTierBracket(0L, "CN-SH", "DEED_TAX", "RESIDENTIAL", "FIRST_HOME",
        new BigDecimal("140.00"), null, new BigDecimal("0.015"), from, null, 1);
    saleTax.publishTierBracket(0L, "CN-SH", "LAT_PREPAY", "RESIDENTIAL", "ANY",
        BigDecimal.ZERO, null, new BigDecimal("0.02"), from, null, 1);

    // SALE_FIRST_HAND: (2,180,000 - 1,090,000) / 1.09 = 1,000,000 net -> VAT 90,000; deed base = 2,000,000 * 1% = 20,000; stamp exempt = 0; LAT estimate = 40,000
    var saleRes = saleTax.calculateSaleBundle(10L, new SaleTaxBundleService.SaleTaxBundleRequest(
        "CN-SH", "SALE_FIRST_HAND", "GENERAL_DEDUCTIBLE", "RESIDENTIAL", "FIRST_HOME",
        new BigDecimal("100.00"), new BigDecimal("2180000.00"), new BigDecimal("1090000.00"),
        "CNY", NOW, true));
    assertEquals(new BigDecimal("1000000.00"), saleRes.vatTaxableBase());
    assertEquals(new BigDecimal("90000.00"), saleRes.vatAmount());
    assertEquals(new BigDecimal("20000.00"), saleRes.deedTaxAmount());
    assertEquals(new BigDecimal("0.00"), saleRes.stampDutyAmount());
    assertEquals("ESTIMATE_ONLY", saleRes.latPrepayStatus());
    assertEquals(new BigDecimal("40000.00"), saleRes.latPrepayEstimate());

    // Higher area bracket (>140m2 -> 1.5%)
    var largeRes = saleTax.calculateSaleBundle(10L, new SaleTaxBundleService.SaleTaxBundleRequest(
        "CN-SH", "SALE_FIRST_HAND", "SIMPLE", "RESIDENTIAL", "FIRST_HOME",
        new BigDecimal("150.00"), new BigDecimal("2180000.00"), BigDecimal.ZERO,
        "CNY", NOW, false));
    assertEquals(new BigDecimal("30000.00"), largeRes.deedTaxAmount());
    assertEquals(new BigDecimal("180000.00"), largeRes.vatAmount());

    // LEASE: Deed tax & LAT are NOT_APPLICABLE; stamp duty applies
    var leaseRes = saleTax.calculateSaleBundle(10L, new SaleTaxBundleService.SaleTaxBundleRequest(
        "CN-SH", "LEASE", null, "RESIDENTIAL", null,
        BigDecimal.ZERO, new BigDecimal("10900.00"), BigDecimal.ZERO,
        "CNY", NOW, false));
    assertEquals("NOT_APPLICABLE", leaseRes.deedTaxStatus());
    assertEquals("NOT_APPLICABLE", leaseRes.latPrepayStatus());
    assertEquals(new BigDecimal("10.00"), leaseRes.stampDutyAmount());
  }
}
