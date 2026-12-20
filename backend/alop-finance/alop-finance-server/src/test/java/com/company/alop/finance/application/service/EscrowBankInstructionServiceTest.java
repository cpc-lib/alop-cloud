package com.company.alop.finance.application.service;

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

class EscrowBankInstructionServiceTest {

  @Test
  void tracksUnknownInboundMortgageAndOutboundRefundBalanceViaOptimisticCas() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:fin_escrow_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE escrow_bank_instruction (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, instruction_no VARCHAR(64) NOT NULL, escrow_account_id BIGINT NOT NULL, direction VARCHAR(16) NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT NOT NULL, amount DECIMAL(18,2) NOT NULL, currency CHAR(3) NOT NULL, bank_ref VARCHAR(128) NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
    }
    EscrowBankInstructionService svc = new EscrowBankInstructionService(
        ds, new AtomicLong(1000L)::incrementAndGet, Clock.fixed(Instant.parse("2026-12-19T12:00:00Z"), ZoneOffset.UTC));

    var inbound = svc.createInstruction(10L, 77L, "INBOUND", "MORTGAGE_DISBURSEMENT", 1L,
        new BigDecimal("1400000.00"), "CNY", true);
    assertEquals("UNKNOWN", inbound.status());
    assertEquals(0, svc.calculateSettledBalance(10L, 77L).compareTo(BigDecimal.ZERO));

    svc.confirmInstructionResult(10L, inbound.id(), 0, "SETTLED", "BANK-REF-1");
    assertThrows(BusinessException.class, () -> svc.confirmInstructionResult(10L, inbound.id(), 0, "FAILED", null));

    var outbound = svc.createInstruction(10L, 77L, "OUTBOUND", "AREA_DIFF_REFUND", 2L,
        new BigDecimal("70000.00"), "CNY", false);
    svc.confirmInstructionResult(10L, outbound.id(), 0, "SETTLED", "BANK-REF-2");
    assertEquals(new BigDecimal("1330000.00"), svc.calculateSettledBalance(10L, 77L));
  }
}
