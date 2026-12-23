package com.company.alop.billing.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class BillingTariffPreviewInvariantTest {

  @Test
  void previewUsesCumulativeTierBoundaries() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:tariff_preview_" + UUID.randomUUID().toString().replace("-", "")
        + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE utility_usage_period (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, meter_id BIGINT NOT NULL, utility_type VARCHAR(32) NOT NULL, billable_usage DECIMAL(20,6) NOT NULL, tariff_plan_id BIGINT NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE utility_tariff_tier (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, tariff_plan_id BIGINT NOT NULL, tier_no INT NOT NULL, threshold_from DECIMAL(20,8) NOT NULL, threshold_to DECIMAL(20,8), time_bucket VARCHAR(32), unit_price DECIMAL(20,8) NOT NULL)");
      st.execute("INSERT INTO utility_usage_period VALUES (601, 10, 501, 'WATER', 12.000000, 701, 'VERIFIED')");
      st.execute("INSERT INTO utility_tariff_tier VALUES (801, 10, 701, 1, 0, 10, NULL, 1.00)");
      st.execute("INSERT INTO utility_tariff_tier VALUES (802, 10, 701, 2, 10, NULL, NULL, 2.00)");
    }

    BillingService service = new BillingService(ds, () -> 1L, Clock.systemUTC());
    assertEquals(new BigDecimal("14.00"), service.previewUtilityCharge(10, 601).estimatedAmount());
  }
}
