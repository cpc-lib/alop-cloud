package cc.ivera.alop.finance.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.finance.infrastructure.persistence.mapper.ReconciliationCenterMapper;
import cc.ivera.alop.finance.infrastructure.reconciliation.AlipayOfficialStatementAdapter;
import cc.ivera.alop.finance.infrastructure.reconciliation.ChannelStatementDownloadPort;
import cc.ivera.alop.finance.infrastructure.reconciliation.RustfsRawStatementArchiveAdapter;
import cc.ivera.alop.finance.infrastructure.reconciliation.RawStatementArchivePort;
import cc.ivera.alop.finance.infrastructure.reconciliation.WechatOfficialStatementAdapter;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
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
import java.util.concurrent.atomic.AtomicReference;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class ReconciliationFiveLayerAndChannelTest {

  private static JdbcDataSource createFullFinanceDs() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:recon5_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE receivable (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, receivable_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, bill_id BIGINT NOT NULL, charge_type VARCHAR(32) NOT NULL, due_date DATE NOT NULL, original_amount DECIMAL(18,2) NOT NULL, adjustment_amount DECIMAL(18,2) NOT NULL DEFAULT 0, receivable_amount DECIMAL(18,2) NOT NULL, allocated_amount DECIMAL(18,2) NOT NULL DEFAULT 0, outstanding_amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE collection_record (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, collection_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, collection_type VARCHAR(32) NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT NOT NULL, currency CHAR(3) NOT NULL, amount DECIMAL(18,2) NOT NULL, allocated_amount DECIMAL(18,2) NOT NULL DEFAULT 0, unallocated_amount DECIMAL(18,2) NOT NULL, collection_date TIMESTAMP NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE payment_allocation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, collection_id BIGINT NOT NULL, receivable_id BIGINT NOT NULL, allocation_amount DECIMAL(18,2) NOT NULL, reserved_invoice_amount DECIMAL(18,2) NOT NULL DEFAULT 0, reserved_refund_amount DECIMAL(18,2) NOT NULL DEFAULT 0, allocation_type VARCHAR(32) NOT NULL, operator_id BIGINT, allocated_at TIMESTAMP NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE invoice_quota_reservation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, allocation_id BIGINT NOT NULL, invoice_application_id BIGINT NOT NULL, reserved_amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE accounting_entry (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, entry_no VARCHAR(64) NOT NULL, business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, posting_type VARCHAR(32) NOT NULL, occurred_at TIMESTAMP NOT NULL, posting_date DATE NOT NULL, status VARCHAR(32) NOT NULL, description VARCHAR(512))");
      st.execute("CREATE TABLE accounting_line (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, entry_id BIGINT NOT NULL, account_code VARCHAR(64) NOT NULL, direction VARCHAR(8) NOT NULL, amount DECIMAL(18,2) NOT NULL, currency CHAR(3) NOT NULL)");
      st.execute("CREATE TABLE channel_statement (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, channel VARCHAR(32) NOT NULL, statement_date DATE NOT NULL, file_id BIGINT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE channel_statement_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, statement_id BIGINT NOT NULL, channel_trade_no VARCHAR(128) NOT NULL, merchant_order_no VARCHAR(128) NULL, trade_type VARCHAR(32) NOT NULL, amount DECIMAL(18,2) NOT NULL, currency CHAR(3) NOT NULL, status VARCHAR(32) NOT NULL, occurred_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE reconciliation_batch (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, batch_no VARCHAR(64) NOT NULL, channel VARCHAR(32) NOT NULL, statement_date DATE NOT NULL, status VARCHAR(32) NOT NULL, total_channel_count BIGINT NOT NULL DEFAULT 0, total_local_count BIGINT NOT NULL DEFAULT 0, matched_count BIGINT NOT NULL DEFAULT 0, exception_count BIGINT NOT NULL DEFAULT 0, started_at TIMESTAMP NULL, finished_at TIMESTAMP NULL)");
      st.execute("CREATE TABLE reconciliation_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, batch_id BIGINT NOT NULL, channel_trade_no VARCHAR(128) NULL, payment_no VARCHAR(64) NULL, channel_amount DECIMAL(18,2) NULL, local_amount DECIMAL(18,2) NULL, channel_status VARCHAR(32) NULL, local_status VARCHAR(32) NULL, result_type VARCHAR(64) NOT NULL, exception_id BIGINT NULL)");
      st.execute("CREATE TABLE reconciliation_exception (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, exception_no VARCHAR(64) NOT NULL, exception_type VARCHAR(64) NOT NULL, severity VARCHAR(16) NOT NULL, business_type VARCHAR(32) NULL, business_id BIGINT NULL, channel_payload VARCHAR(2048) NULL, local_payload VARCHAR(2048) NULL, status VARCHAR(32) NOT NULL, owner_user_id BIGINT NULL, resolution_type VARCHAR(64) NULL, resolution_reason VARCHAR(1024) NULL, resolved_by BIGINT NULL, resolved_at TIMESTAMP NULL)");
    }
    return ds;
  }

  @Test
  void detectsL3L4L5DiscrepanciesAndBlocksAgreementCloseUntilResolved() throws Exception {
    JdbcDataSource ds = createFullFinanceDs();
    SqlSessionFactory factory = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(ReconciliationCenterMapper.class), List.of("mapper/ReconciliationCenterMapper.xml"));
    Clock clock = Clock.fixed(Instant.parse("2026-12-20T09:30:00Z"), ZoneOffset.UTC);
    ReconciliationCenterService service = new ReconciliationCenterService(
        factory, new AtomicLong(5000L)::incrementAndGet, clock);

    long tenantId = 100L;
    long agreementId = 700L;
    LocalDate date = LocalDate.of(2026, 12, 19);

    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      // Settled receivable for agreement 700 (no receivable blocker)
      st.execute("INSERT INTO receivable VALUES (1, 100, 'AR-1', 300, 700, 1, 'RENT', '2026-12-19', 1000.00, 0, 1000.00, 1000.00, 0.00, 'SETTLED', 1, '2026-12-19 10:00:00', '2026-12-19 10:00:00')");
      // L3 mismatch: collection recorded allocated=1000.00, actual posted allocation=999.99
      st.execute("INSERT INTO collection_record VALUES (10, 100, 'COL-L3', 300, 'RECEIPT', 'PAYMENT', 1001, 'CNY', 1000.00, 1000.00, 0.00, '2026-12-19 10:00:00', 'ALLOCATED', 1)");
      st.execute("INSERT INTO payment_allocation (id, tenant_id, collection_id, receivable_id, allocation_amount, allocation_type, operator_id, allocated_at, status) VALUES (20, 100, 10, 1, 999.99, 'MANUAL', 1, '2026-12-19 10:05:00', 'POSTED')");
      // L4 mismatch: over-invoiced Nuonuo quota reservation (1000.00 > 999.99)
      st.execute("INSERT INTO invoice_quota_reservation VALUES (30, 100, 20, 9001, 1000.00, 'ISSUED', 0, '2026-12-19 10:10:00', '2026-12-19 10:10:00')");
      // L5 imbalance: DEBIT=1000.00 vs CREDIT=999.99
      st.execute("INSERT INTO accounting_entry VALUES (40, 100, 'JE-L5', 'ALLOCATION', 20, 'POST', '2026-12-19 10:05:00', '2026-12-19', 'POSTED', 'imbalanced')");
      st.execute("INSERT INTO accounting_line VALUES (41, 100, 40, '1002_BANK', 'DEBIT', 1000.00, 'CNY')");
      st.execute("INSERT INTO accounting_line VALUES (42, 100, 40, '1122_AR', 'CREDIT', 999.99, 'CNY')");
    }

    // Before five-layer check: agreement close is ready
    assertTrue(service.checkAgreementCloseReadiness(tenantId, agreementId).ready());

    // Run L3 + L4 + L5 check
    ReconciliationCenterService.FiveLayerReconciliationReport report =
        service.runFiveLayerCheck(tenantId, date);
    assertFalse(report.balanced());
    assertEquals(1, report.l3CollectionAllocationMismatches());
    assertEquals(1, report.l4InvoiceQuotaMismatches());
    assertEquals(1, report.l5LedgerImbalances());
    assertEquals(3, report.totalExceptionsRecorded());

    // Agreement CLOSED gate is now blocked by CRITICAL reconciliation exceptions!
    ReconciliationCenterService.AgreementCloseReadiness blocked =
        service.checkAgreementCloseReadiness(tenantId, agreementId);
    assertFalse(blocked.ready());
    assertEquals(3L, blocked.openCriticalReconciliationCount());
    assertTrue(blocked.blockers().contains("OPEN_CRITICAL_RECONCILIATION_EXCEPTIONS"));
  }

  @Test
  void pullsWechatAndAlipayStatementsWithTenantDirectIsolationAndMinioArchive() throws Exception {
    JdbcDataSource ds = createFullFinanceDs();
    SqlSessionFactory factory = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(ReconciliationCenterMapper.class), List.of("mapper/ReconciliationCenterMapper.xml"));

    String sampleWxCsv = String.join("\n",
        "交易时间,商户号,微信订单号,商户订单号,交易状态,总金额",
        "`2026-12-19 10:15:00,`1600001001,`42000012345,`COL-WX-1,`SUCCESS,`1280.50",
        "总交易单数,1");
    String sampleAliCsv = String.join("\n",
        "支付宝交易号,商户订单号,交易类型,完成时间,金额,状态",
        "2026121922001,COL-ALI-1,PAYMENT,2026-12-19 11:20:00,2500.00,TRADE_SUCCESS");

    AtomicReference<String> archivedKey = new AtomicReference<>();
    RawStatementArchivePort fakeRustfs = (tenantId, channel, statementDate, raw, sha256) -> {
      String key = RustfsRawStatementArchiveAdapter.buildObjectKey(tenantId, channel, statementDate, sha256);
      archivedKey.set(key);
      return new RawStatementArchivePort.ArchivedStatementFile("alop-recon", key, sha256, raw.length(), "RUSTFS");
    };

    ChannelStatementDownloadPort wechat = new WechatOfficialStatementAdapter((b, d) -> sampleWxCsv);
    ChannelStatementDownloadPort alipay = new AlipayOfficialStatementAdapter((b, d) -> sampleAliCsv);

    ReconciliationCenterService service = new ReconciliationCenterService(
        factory, new AtomicLong(8000L)::incrementAndGet, Clock.systemUTC(), List.of(wechat, alipay), fakeRustfs);

    LocalDate date = LocalDate.of(2026, 12, 19);

    // Fail-closed: TENANT_DIRECT without credential_ref must be rejected!
    assertThrows(BusinessException.class, () ->
        service.pullAndArchiveStatement(100L, "WECHAT", "TENANT_DIRECT", "1600001001", "", date));
    assertThrows(BusinessException.class, () ->
        service.pullAndArchiveStatement(100L, "ALIPAY", "TENANT_DIRECT", "2088001", null, date));

    // With valid credential_ref: downloads, hashes, archives to MinIO, and imports idempotently
    ReconciliationCenterService.StatementPullResult wxRes = service.pullAndArchiveStatement(
        100L, "WECHAT", "TENANT_DIRECT", "1600001001", "secret://tenant/100/wechat", date);
    assertEquals(1, wxRes.importedCount());
    assertEquals("alop-recon", wxRes.archiveBucket());
    assertTrue(wxRes.archiveObjectKey().startsWith("reconciliation/100/WECHAT/2026-12-19/"));
    assertEquals(64, wxRes.sha256Hex().length());
    assertEquals(archivedKey.get(), wxRes.archiveObjectKey());

    ReconciliationCenterService.StatementPullResult aliRes = service.pullAndArchiveStatement(
        200L, "ALIPAY", "TENANT_DIRECT", "2088002", "secret://tenant/200/alipay", date);
    assertEquals(1, aliRes.importedCount());
    assertTrue(aliRes.archiveObjectKey().startsWith("reconciliation/200/ALIPAY/2026-12-19/"));
  }
}
