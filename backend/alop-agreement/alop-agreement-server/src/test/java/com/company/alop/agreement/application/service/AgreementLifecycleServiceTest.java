package com.company.alop.agreement.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class AgreementLifecycleServiceTest {

  @Test
  void executesOptimisticCasAgreementLifecycle() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:ag_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE agreement (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_no VARCHAR(64) NOT NULL, agreement_type VARCHAR(32) NOT NULL, customer_id BIGINT NOT NULL, source_quotation_version_id BIGINT NOT NULL, source_reservation_id BIGINT NOT NULL, sign_time TIMESTAMP NULL, start_time TIMESTAMP NOT NULL, end_time TIMESTAMP NOT NULL, currency CHAR(3) NOT NULL, total_amount DECIMAL(18,2) NOT NULL, deposit_amount DECIMAL(18,2) NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, expiry_stage VARCHAR(16) NOT NULL DEFAULT 'NONE', version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE agreement_sign_process (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, reservation_id BIGINT NOT NULL, process_status VARCHAR(32) NOT NULL, asset_commit_status VARCHAR(32) NOT NULL, agreement_commit_status VARCHAR(32) NOT NULL, retry_count INT NOT NULL DEFAULT 0, request_id VARCHAR(128) NOT NULL, updated_at TIMESTAMP NOT NULL)");
    }

    AgreementLifecycleService service = new AgreementLifecycleService(
        ds, new AtomicLong(1000L)::incrementAndGet, Clock.systemUTC());
    AgreementLifecycleService.AgreementRecord ag = service.createDraft(
        10L, "AG-001", "LEASE", 501L, 601L, 701L,
        Instant.parse("2026-12-20T00:00:00Z"), Instant.parse("2027-12-20T00:00:00Z"),
        "CNY", new BigDecimal("120000.00"), new BigDecimal("20000.00"));
    assertEquals("DRAFT", ag.status());

    // Stale version fails
    assertThrows(BusinessException.class, () -> service.submit(10L, ag.id(), 99));
    service.submit(10L, ag.id(), 0);
    service.sign(10L, ag.id(), 1, "req-sign-001");
    assertEquals("SIGNED", service.findAgreement(10L, ag.id()).orElseThrow().status());

    service.requestTermination(10L, ag.id(), 2);
    service.close(10L, ag.id(), 3);
    assertEquals("CLOSED", service.findAgreement(10L, ag.id()).orElseThrow().status());
  }
}
