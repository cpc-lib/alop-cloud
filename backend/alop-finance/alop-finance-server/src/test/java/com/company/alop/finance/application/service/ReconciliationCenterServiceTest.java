package com.company.alop.finance.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.finance.infrastructure.persistence.mapper.ReconciliationCenterMapper;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class ReconciliationCenterServiceTest {

  private static JdbcDataSource createDataSource() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:recon_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE collection_record ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, collection_no VARCHAR(64) NOT NULL, "
          + "customer_id BIGINT NOT NULL, collection_type VARCHAR(32) NOT NULL, source_type VARCHAR(32) NOT NULL, "
          + "source_id BIGINT NOT NULL, currency CHAR(3) NOT NULL, amount DECIMAL(18,2) NOT NULL, "
          + "allocated_amount DECIMAL(18,2) NOT NULL DEFAULT 0, unallocated_amount DECIMAL(18,2) NOT NULL, "
          + "collection_date TIMESTAMP NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE channel_statement ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, "
          + "statement_date DATE NOT NULL, file_id BIGINT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE channel_statement_item ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, statement_id BIGINT NOT NULL, "
          + "channel_trade_no VARCHAR(128) NOT NULL, merchant_order_no VARCHAR(128) NULL, "
          + "trade_type VARCHAR(32) NOT NULL, amount DECIMAL(18,2) NOT NULL, currency CHAR(3) NOT NULL, "
          + "status VARCHAR(32) NOT NULL, occurred_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE reconciliation_batch ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, batch_no VARCHAR(64) NOT NULL, "
          + "channel VARCHAR(32) NOT NULL, statement_date DATE NOT NULL, status VARCHAR(32) NOT NULL, "
          + "total_channel_count BIGINT NOT NULL DEFAULT 0, total_local_count BIGINT NOT NULL DEFAULT 0, "
          + "matched_count BIGINT NOT NULL DEFAULT 0, exception_count BIGINT NOT NULL DEFAULT 0, "
          + "started_at TIMESTAMP NULL, finished_at TIMESTAMP NULL)");
      st.execute("CREATE TABLE reconciliation_item ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, batch_id BIGINT NOT NULL, "
          + "channel_trade_no VARCHAR(128) NULL, payment_no VARCHAR(64) NULL, "
          + "channel_amount DECIMAL(18,2) NULL, local_amount DECIMAL(18,2) NULL, "
          + "channel_status VARCHAR(32) NULL, local_status VARCHAR(32) NULL, "
          + "result_type VARCHAR(64) NOT NULL, exception_id BIGINT NULL)");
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

  private static void seedCollection(
      JdbcDataSource ds, long id, long tenantId, String collNo, long sourceId,
      BigDecimal amount, LocalDateTime date) throws Exception {
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute(String.format(
          "INSERT INTO collection_record (id, tenant_id, collection_no, customer_id, collection_type, source_type, source_id, currency, amount, allocated_amount, unallocated_amount, collection_date, status, version) "
              + "VALUES (%d, %d, '%s', 300, 'RECEIPT', 'PAYMENT', %d, 'CNY', %s, 0, %s, '%s', 'OPEN', 0)",
          id, tenantId, collNo, sourceId, amount.toPlainString(), amount.toPlainString(),
          date.toString().replace('T', ' ')));
    }
  }

  @Test
  void zeroToleranceMismatchChannelOnlyLocalOnlyCrossDayAndResolutionAudit() throws Exception {
    JdbcDataSource ds = createDataSource();
    SqlSessionFactory factory = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(ReconciliationCenterMapper.class), List.of("mapper/ReconciliationCenterMapper.xml"));
    Clock clock = Clock.fixed(Instant.parse("2026-12-20T09:30:00Z"), ZoneOffset.UTC);
    ReconciliationCenterService service = new ReconciliationCenterService(
        factory, new AtomicLong(1000L)::incrementAndGet, clock);

    long tenantA = 100L;
    long tenantB = 200L;
    LocalDate date = LocalDate.of(2026, 12, 19);

    // Local collections for tenant A
    seedCollection(ds, 1L, tenantA, "COL-MATCH", 5001L, new BigDecimal("1000.00"), date.atTime(10, 0));
    seedCollection(ds, 2L, tenantA, "COL-DIFF", 5002L, new BigDecimal("1000.00"), date.atTime(11, 0));
    seedCollection(ds, 3L, tenantA, "COL-LOCAL-ONLY", 5003L, new BigDecimal("500.00"), date.atTime(14, 0));
    // Local collection for tenant B (must stay isolated!)
    seedCollection(ds, 4L, tenantB, "COL-OTHER-TENANT", 6001L, new BigDecimal("888.00"), date.atTime(12, 0));

    // Import channel statement for tenant A (includes 0.01 RMB mismatch, channel-only, and cross-day 23:58)
    ReconciliationCenterService.StatementImportResult imp = service.importChannelStatement(
        tenantA,
        "WECHAT",
        date,
        null,
        List.of(
            new ReconciliationCenterService.StatementItemInput(
                "WX-001", "COL-MATCH", "PAYMENT", new BigDecimal("1000.00"), "CNY", "SUCCEEDED", date.atTime(10, 0)),
            new ReconciliationCenterService.StatementItemInput(
                "WX-002", "COL-DIFF", "PAYMENT", new BigDecimal("1000.01"), "CNY", "SUCCEEDED", date.atTime(11, 0)),
            new ReconciliationCenterService.StatementItemInput(
                "WX-003", "COL-MISSING-LOCAL", "PAYMENT", new BigDecimal("200.00"), "CNY", "SUCCEEDED", date.atTime(15, 0)),
            new ReconciliationCenterService.StatementItemInput(
                "WX-004", "COL-LATE", "PAYMENT", new BigDecimal("300.00"), "CNY", "SUCCEEDED", date.atTime(23, 58))));
    assertEquals(4, imp.importedCount());
    assertEquals(0, imp.skippedCount());

    // Idempotent duplicate import skips already-imported tradeNos
    ReconciliationCenterService.StatementImportResult impDup = service.importChannelStatement(
        tenantA,
        "WECHAT",
        date,
        null,
        List.of(new ReconciliationCenterService.StatementItemInput(
            "WX-001", "COL-MATCH", "PAYMENT", new BigDecimal("1000.00"), "CNY", "SUCCEEDED", date.atTime(10, 0))));
    assertEquals(0, impDup.importedCount());
    assertEquals(1, impDup.skippedCount());

    ReconciliationCenterService.ReconciliationBatchSummary batch =
        service.executeReconciliationBatch(tenantA, "WECHAT", date);
    assertEquals("EXCEPTION", batch.status());
    assertEquals(4L, batch.totalChannelCount());
    assertEquals(3L, batch.totalLocalCount());
    assertEquals(1L, batch.matchedCount());
    assertEquals(4L, batch.exceptionCount());

    List<ReconciliationCenterService.ReconciliationItemView> items =
        service.listBatchItems(tenantA, batch.id(), null, 50);
    assertEquals(5, items.size());
    assertTrue(items.stream().anyMatch(i -> "MATCHED".equals(i.resultType()) && "WX-001".equals(i.channelTradeNo())));
    assertTrue(items.stream().anyMatch(i ->
        "AMOUNT_MISMATCH".equals(i.resultType())
            && "WX-002".equals(i.channelTradeNo())
            && new BigDecimal("0.01").compareTo(i.diffAmount()) == 0));
    assertTrue(items.stream().anyMatch(i -> "CHANNEL_ONLY".equals(i.resultType()) && "WX-003".equals(i.channelTradeNo())));
    assertTrue(items.stream().anyMatch(i -> "PENDING_NEXT_DAY".equals(i.resultType()) && "WX-004".equals(i.channelTradeNo())));
    assertTrue(items.stream().anyMatch(i -> "LOCAL_ONLY".equals(i.resultType()) && "COL-LOCAL-ONLY".equals(i.paymentNo())));

    // Tenant B sees zero batches and zero exceptions
    assertEquals(0, service.listBatches(tenantB, null, null, null, 20).size());
    assertEquals(0, service.listExceptions(tenantB, null, null, null, 20).size());

    // Overview reflects 1 CRITICAL open exception (0.01 RMB mismatch)
    ReconciliationCenterService.ReconciliationOverview overview = service.getOverview(tenantA);
    assertEquals("EXCEPTION", overview.latestBatchStatus());
    assertEquals(4L, overview.openExceptionCount());
    assertEquals(1L, overview.criticalExceptionCount());

    // Resolution requires mandatory reason & allowed resolutionType
    ReconciliationCenterService.ReconciliationExceptionView criticalEx =
        service.listExceptions(tenantA, "OPEN", "CRITICAL", null, 10).get(0);
    assertEquals("AMOUNT_MISMATCH", criticalEx.exceptionType());

    assertThrows(IllegalArgumentException.class, () ->
        service.resolveException(tenantA, criticalEx.id(), "ADJUSTMENT_REQUESTED", "  ", 9001L));
    assertThrows(IllegalArgumentException.class, () ->
        service.resolveException(tenantA, criticalEx.id(), "INVALID_TYPE", "checked", 9001L));

    ReconciliationCenterService.ReconciliationExceptionView resolved =
        service.resolveException(tenantA, criticalEx.id(), "ADJUSTMENT_REQUESTED", "核实为手续费差额0.01元，已发起独立调整单", 9001L);
    assertEquals("RESOLVED", resolved.status());
    assertEquals(9001L, resolved.resolvedBy());

    // Double resolution rejected with 409
    assertThrows(BusinessException.class, () ->
        service.resolveException(tenantA, criticalEx.id(), "MANUAL_CLOSED", "duplicate close", 9001L));
  }

  @Test
  void matchedBatchWhenAllAmountsMatchExactly() throws Exception {
    JdbcDataSource ds = createDataSource();
    SqlSessionFactory factory = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(ReconciliationCenterMapper.class), List.of("mapper/ReconciliationCenterMapper.xml"));
    ReconciliationCenterService service = new ReconciliationCenterService(
        factory, new AtomicLong(2000L)::incrementAndGet, Clock.systemUTC());

    LocalDate date = LocalDate.of(2026, 12, 18);
    seedCollection(ds, 10L, 100L, "COL-OK-1", 7001L, new BigDecimal("2500.50"), date.atTime(15, 0));
    service.importChannelStatement(100L, "ALIPAY", date, null, List.of(
        new ReconciliationCenterService.StatementItemInput(
            "ALI-001", "COL-OK-1", "PAYMENT", new BigDecimal("2500.50"), "CNY", "SUCCEEDED", date.atTime(15, 0))));

    ReconciliationCenterService.ReconciliationBatchSummary batch =
        service.executeReconciliationBatch(100L, "ALIPAY", date);
    assertEquals("MATCHED", batch.status());
    assertEquals(1L, batch.matchedCount());
    assertEquals(0L, batch.exceptionCount());
  }
}
