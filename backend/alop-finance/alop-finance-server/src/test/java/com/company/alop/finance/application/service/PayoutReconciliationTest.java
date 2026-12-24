package com.company.alop.finance.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.finance.infrastructure.persistence.mapper.ReconciliationCenterMapper;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class PayoutReconciliationTest {

  private static JdbcDataSource createDs() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:payrecon_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE channel_statement ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, "
          + "statement_date DATE NOT NULL, file_id BIGINT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE channel_statement_item ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, statement_id BIGINT NOT NULL, "
          + "channel_trade_no VARCHAR(128) NOT NULL, merchant_order_no VARCHAR(128) NULL, "
          + "trade_type VARCHAR(32) NOT NULL, amount DECIMAL(18,2) NOT NULL, currency CHAR(3) NOT NULL, "
          + "status VARCHAR(32) NOT NULL, occurred_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE reconciliation_exception ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, exception_no VARCHAR(64) NOT NULL, "
          + "exception_type VARCHAR(64) NOT NULL, severity VARCHAR(16) NOT NULL, "
          + "business_type VARCHAR(32) NULL, business_id BIGINT NULL, "
          + "channel_payload VARCHAR(2048) NULL, local_payload VARCHAR(2048) NULL, "
          + "status VARCHAR(32) NOT NULL, owner_user_id BIGINT NULL, "
          + "resolution_type VARCHAR(64) NULL, resolution_reason VARCHAR(1024) NULL, "
          + "resolved_by BIGINT NULL, resolved_at TIMESTAMP NULL)");
    }
    return ds;
  }

  @Test
  void reconcilesWithdrawOrdersAgainstChannelTransferStatementsZeroTolerance() throws Exception {
    JdbcDataSource ds = createDs();
    SqlSessionFactory factory = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(ReconciliationCenterMapper.class), List.of("mapper/ReconciliationCenterMapper.xml"));
    Clock clock = Clock.fixed(Instant.parse("2026-12-24T01:00:00Z"), ZoneOffset.UTC);
    ReconciliationCenterService service = new ReconciliationCenterService(
        factory, new AtomicLong(3000L)::incrementAndGet, clock);

    long tenantId = 100L;
    LocalDate date = LocalDate.of(2026, 12, 23);

    service.importChannelStatement(tenantId, "WECHAT", date, null, List.of(
        new ReconciliationCenterService.StatementItemInput(
            "TB-OK", "WD-OK", "TRANSFER", new BigDecimal("500.00"), "CNY", "SUCCEEDED", date.atTime(10, 0)),
        new ReconciliationCenterService.StatementItemInput(
            "TB-DIFF", "WD-DIFF", "TRANSFER", new BigDecimal("350.01"), "CNY", "SUCCEEDED", date.atTime(11, 0)),
        new ReconciliationCenterService.StatementItemInput(
            "TB-CH-ONLY", "WD-GHOST", "PAYOUT", new BigDecimal("200.00"), "CNY", "SUCCEEDED", date.atTime(12, 0)),
        // PAYMENT row must be ignored by payout reconciliation
        new ReconciliationCenterService.StatementItemInput(
            "PAY-SKIP", "COL-1", "PAYMENT", new BigDecimal("999.00"), "CNY", "SUCCEEDED", date.atTime(9, 0))));

    ReconciliationCenterService.PayoutReconciliationReport report = service.reconcilePayouts(
        tenantId, "WECHAT", date, List.of(
            new ReconciliationCenterService.PayoutSnapshot("WD-OK", "WECHAT_TRANSFER", new BigDecimal("500.00"), "SUCCEEDED", "TB-OK"),
            new ReconciliationCenterService.PayoutSnapshot("WD-DIFF", "WECHAT_TRANSFER", new BigDecimal("350.00"), "SUCCEEDED", "TB-DIFF"),
            new ReconciliationCenterService.PayoutSnapshot("WD-LOCAL-ONLY", "WECHAT_TRANSFER", new BigDecimal("180.00"), "SUCCEEDED", "TB-LC"),
            new ReconciliationCenterService.PayoutSnapshot("WD-UNK", "WECHAT_TRANSFER", new BigDecimal("420.00"), "UNKNOWN", null)));

    assertFalse(report.balanced());
    assertEquals(1, report.matchedCount());
    assertEquals(1, report.mismatchCount());
    assertEquals(1, report.channelOnlyCount());
    assertEquals(1, report.localOnlyCount());
    assertEquals(1, report.unknownStaleCount());
    assertEquals(4, report.exceptionNos().size());
    assertTrue(service.listExceptions(tenantId, "OPEN", "CRITICAL", "PAYOUT_AMOUNT_MISMATCH", 10).size() == 1);
  }
}
