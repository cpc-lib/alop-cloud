package com.company.alop.payment.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class PaymentEscrowRoutingTest {

  @Test
  void failsClosedWithoutEscrowMerchantAndMatchesBoundEscrowAccount() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:pay_escrow_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE tenant_payment_merchant (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, merchant_mode VARCHAR(32) NOT NULL, merchant_id VARCHAR(128) NOT NULL, app_id VARCHAR(128), credential_ref VARCHAR(512) NOT NULL, certificate_ref VARCHAR(512), status VARCHAR(32) NOT NULL, priority INT NOT NULL DEFAULT 100, effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP NULL, created_by BIGINT, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, version INT NOT NULL DEFAULT 0, account_purpose VARCHAR(32) NOT NULL DEFAULT 'OPERATING', escrow_account_id BIGINT NULL)");
    }
    Instant now = Instant.parse("2026-12-19T12:00:00Z");
    PaymentLifecycleService svc = new PaymentLifecycleService(
        ds, new AtomicLong(1000L)::incrementAndGet, Clock.fixed(now, ZoneOffset.UTC));

    // Operating merchant must NOT satisfy escrow account check
    svc.createMerchant(10L, "WECHAT", "TENANT_MERCHANT", "OP-MCH-1", "wx1", "secret://op", null,
        now.minusSeconds(3600), null, 1L);
    BusinessException denied = assertThrows(BusinessException.class,
        () -> svc.requireActiveEscrowMerchantConfigId(10L, "WECHAT", 77L));
    assertEquals("ESCROW_MERCHANT_NOT_CONFIGURED", denied.error().code());
    assertEquals(409, denied.error().httpStatus());

    // Bound ESCROW merchant passes for escrowAccountId=77, still fails for 88
    svc.createEscrowMerchant(10L, "WECHAT", "TENANT_MERCHANT", "ESC-MCH-77", "wx2", "secret://esc", null,
        now.minusSeconds(3600), null, 77L, 1L);
    assertTrue(svc.requireActiveEscrowMerchantConfigId(10L, "WECHAT", 77L) > 0);
    assertThrows(BusinessException.class, () -> svc.requireActiveEscrowMerchantConfigId(10L, "WECHAT", 88L));
  }
}
