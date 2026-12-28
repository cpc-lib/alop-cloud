package cc.ivera.alop.billing.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cc.ivera.alop.billing.domain.model.BillingDomainException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class BillingTariffPreviewInvariantTest {

  private JdbcDataSource createSchema() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:tariff_preview_" + UUID.randomUUID().toString().replace("-", "")
        + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE utility_usage_period (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, meter_id BIGINT NOT NULL, utility_type VARCHAR(32) NOT NULL, billable_usage DECIMAL(20,6) NOT NULL, tariff_plan_id BIGINT NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE utility_tariff_plan (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, tariff_code VARCHAR(64) NOT NULL, tariff_name VARCHAR(128) NOT NULL, utility_type VARCHAR(32) NOT NULL, pricing_mode VARCHAR(32) NOT NULL, currency CHAR(3) NOT NULL, unit_code VARCHAR(16) NOT NULL, version_no INT NOT NULL, effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP, status VARCHAR(32) NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE utility_tariff_policy_ext (tariff_plan_id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, meter_multiplier_default DECIMAL(12,4) NOT NULL, loss_factor_pct DECIMAL(8,4) NOT NULL, allocation_method VARCHAR(32) NOT NULL, min_charge_amount DECIMAL(18,2) NOT NULL, peak_hours_desc VARCHAR(255), remark VARCHAR(500), version INT NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE utility_tariff_tier (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, tariff_plan_id BIGINT NOT NULL, tier_no INT NOT NULL, threshold_from DECIMAL(20,8) NOT NULL, threshold_to DECIMAL(20,8), time_bucket VARCHAR(32), unit_price DECIMAL(20,8) NOT NULL)");
    }
    return ds;
  }

  @Test
  void previewUsesCumulativeTierBoundariesAndLossAndMinCharge() throws Exception {
    JdbcDataSource ds = createSchema();
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("INSERT INTO utility_usage_period VALUES (601, 10, 501, 'WATER', 12.000000, 701, 'VERIFIED')");
      st.execute("INSERT INTO utility_tariff_plan VALUES (701, 10, 'WATER-TIER', 'Water Tier', 'WATER', 'TIERED', 'CNY', 'M3', 1, CURRENT_TIMESTAMP, NULL, 'ACTIVE', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
      st.execute("INSERT INTO utility_tariff_tier VALUES (801, 10, 701, 1, 0, 10, NULL, 1.00)");
      st.execute("INSERT INTO utility_tariff_tier VALUES (802, 10, 701, 2, 10, NULL, NULL, 2.00)");
    }

    BillingService service = new BillingService(ds, () -> 1L, Clock.systemUTC());
    assertEquals(new BigDecimal("14.00"), service.previewUtilityCharge(10, 601).estimatedAmount());
  }

  @Test
  void previewRejectsTimeOfUseInsteadOfMiscalculatingAsTiered() throws Exception {
    JdbcDataSource ds = createSchema();
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("INSERT INTO utility_usage_period VALUES (602, 10, 502, 'ELECTRICITY', 100.000000, 702, 'VERIFIED')");
      st.execute("INSERT INTO utility_tariff_plan VALUES (702, 10, 'ELEC-TOU', 'Elec TOU', 'ELECTRICITY', 'TIME_OF_USE', 'CNY', 'KWH', 1, CURRENT_TIMESTAMP, NULL, 'ACTIVE', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
      st.execute("INSERT INTO utility_tariff_tier VALUES (811, 10, 702, 1, 0, NULL, 'PEAK', 1.25)");
      st.execute("INSERT INTO utility_tariff_tier VALUES (812, 10, 702, 2, 0, NULL, 'VALLEY', 0.45)");
    }

    BillingService service = new BillingService(ds, () -> 1L, Clock.systemUTC());
    BillingDomainException ex = assertThrows(BillingDomainException.class, () -> service.previewUtilityCharge(10, 602));
    assertEquals("UTILITY_TOU_USAGE_REQUIRED", ex.code());
  }
}
