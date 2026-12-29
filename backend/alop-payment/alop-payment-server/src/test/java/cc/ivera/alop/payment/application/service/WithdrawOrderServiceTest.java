package cc.ivera.alop.payment.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import cc.ivera.alop.payment.infrastructure.payout.AlipayUniTransferAdapter;
import cc.ivera.alop.payment.infrastructure.payout.BankFallbackPayoutAdapter;
import cc.ivera.alop.payment.infrastructure.payout.PayoutChannelPort;
import cc.ivera.alop.payment.infrastructure.payout.WechatV3TransferBillAdapter;
import cc.ivera.alop.payment.infrastructure.persistence.mapper.WithdrawOrderMapper;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class WithdrawOrderServiceTest {

  private static JdbcDataSource createDs() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:wd_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE withdraw_order ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, withdraw_no VARCHAR(64) NOT NULL, "
          + "applicant_user_id BIGINT NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT NOT NULL, "
          + "channel VARCHAR(32) NOT NULL, merchant_mode VARCHAR(32) NOT NULL, credential_ref VARCHAR(256) NULL, "
          + "amount DECIMAL(18,2) NOT NULL, currency CHAR(3) NOT NULL DEFAULT 'CNY', "
          + "payee_name VARCHAR(64) NULL, payee_account_masked VARCHAR(128) NULL, payee_bank_name VARCHAR(128) NULL, "
          + "original_payment_no VARCHAR(64) NULL, status VARCHAR(32) NOT NULL, provider_bill_no VARCHAR(128) NULL, "
          + "fail_reason VARCHAR(512) NULL, reviewed_by BIGINT NULL, reviewed_at TIMESTAMP NULL, "
          + "finished_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
    }
    return ds;
  }

  @Test
  void enforcesDualReviewMaskingFailClosedCredentialAndUnknownNoBlindRetry() throws Exception {
    JdbcDataSource ds = createDs();
    SqlSessionFactory factory = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(WithdrawOrderMapper.class), List.of("mapper/WithdrawOrderMapper.xml"));
    Clock clock = Clock.fixed(Instant.parse("2026-12-23T12:00:00Z"), ZoneOffset.UTC);

    PayoutChannelPort wxTransfer = new WechatV3TransferBillAdapter("WECHAT_TRANSFER",
        new WechatV3TransferBillAdapter.Transport() {
          @Override
          public PayoutChannelPort.PayoutResult postTransferBill(PayoutChannelPort.PayoutRequest req) {
            return new PayoutChannelPort.PayoutResult("WAIT_USER_CONFIRM", "WX-TB-001", null);
          }

          @Override
          public PayoutChannelPort.PayoutResult getTransferBill(String no, String mode, String ref) {
            return new PayoutChannelPort.PayoutResult("SUCCEEDED", "WX-TB-001", null);
          }
        });

    PayoutChannelPort aliTimeoutThenSuccess = new AlipayUniTransferAdapter("ALIPAY_TRANSFER",
        new AlipayUniTransferAdapter.Transport() {
          @Override
          public PayoutChannelPort.PayoutResult executeTransfer(PayoutChannelPort.PayoutRequest req) {
            return new PayoutChannelPort.PayoutResult("UNKNOWN", null, "read timeout");
          }

          @Override
          public PayoutChannelPort.PayoutResult queryTransfer(String no, String mode, String ref) {
            return new PayoutChannelPort.PayoutResult("SUCCEEDED", "ALI-TB-999", null);
          }
        });

    WithdrawOrderService service = new WithdrawOrderService(
        factory,
        new AtomicLong(1000L)::incrementAndGet,
        clock,
        List.of(wxTransfer, aliTimeoutThenSuccess, new BankFallbackPayoutAdapter()));

    // 1. Large deposit bank fallback forces PENDING_REVIEW and masks card number
    WithdrawOrderService.WithdrawOrderView bankReq = service.createWithdrawRequest(
        100L, 5001L,
        new WithdrawOrderService.CreateWithdrawCmd(
            "WD-BANK-1", "DEPOSIT_REFUND", 701L, "BANK_FALLBACK",
            "TENANT_DIRECT", "secret://t100/bank", new BigDecimal("6000.00"), "CNY",
            "张三", "6222020200001234", "工商银行", null));
    assertEquals("PENDING_REVIEW", bankReq.status());
    assertEquals("****1234", bankReq.payeeAccountMasked());

    // Idempotent duplicate returns same order
    WithdrawOrderService.WithdrawOrderView dup = service.createWithdrawRequest(
        100L, 5001L,
        new WithdrawOrderService.CreateWithdrawCmd(
            "WD-BANK-1", "DEPOSIT_REFUND", 701L, "BANK_FALLBACK",
            "TENANT_DIRECT", "secret://t100/bank", new BigDecimal("6000.00"), "CNY",
            "张三", "6222020200001234", "工商银行", null));
    assertEquals(bankReq.id(), dup.id());

    // 2. WeChat V3 transfer-bills WAIT_USER_CONFIRM -> user confirm receipt -> SUCCEEDED
    WithdrawOrderService.WithdrawOrderView wxReq = service.createWithdrawRequest(
        100L, 5002L,
        new WithdrawOrderService.CreateWithdrawCmd(
            "WD-WX-1", "TECHNICIAN_COMMISSION", 801L, "WECHAT_TRANSFER",
            "TENANT_DIRECT", "secret://t100/wechat", new BigDecimal("350.00"), "CNY",
            "李师傅", "wx-openid-1234", null, null));
    assertEquals("FROZEN", wxReq.status());

    WithdrawOrderService.WithdrawOrderView waiting =
        service.approveAndDispatch(100L, wxReq.id(), wxReq.version(), 9001L, "wx-openid-1234");
    assertEquals("WAIT_USER_CONFIRM", waiting.status());
    assertEquals("WX-TB-001", waiting.providerBillNo());

    // Other user cannot confirm someone else's transfer
    assertThrows(BusinessException.class, () ->
        service.confirmUserReceipt(100L, 9999L, waiting.id(), waiting.version()));

    WithdrawOrderService.WithdrawOrderView wxDone =
        service.confirmUserReceipt(100L, 5002L, waiting.id(), waiting.version());
    assertEquals("SUCCEEDED", wxDone.status());

    // 3. Alipay timeout enters UNKNOWN -> blocks blind retry -> reconcileUnknown recovers truth
    WithdrawOrderService.WithdrawOrderView aliReq = service.createWithdrawRequest(
        100L, 5003L,
        new WithdrawOrderService.CreateWithdrawCmd(
            "WD-ALI-1", "OWNER_SETTLEMENT", 901L, "ALIPAY_TRANSFER",
            "TENANT_DIRECT", "secret://t100/alipay", new BigDecimal("1200.00"), "CNY",
            "王业主", "wang@example.com", null, null));
    WithdrawOrderService.WithdrawOrderView unknown =
        service.approveAndDispatch(100L, aliReq.id(), aliReq.version(), 9001L, "wang@example.com");
    assertEquals("UNKNOWN", unknown.status());

    // Blind retry MUST be blocked!
    BusinessException blocked = assertThrows(BusinessException.class, () ->
        service.approveAndDispatch(100L, unknown.id(), unknown.version(), 9001L, "wang@example.com"));
    assertTrue(blocked.error().code().contains("UNKNOWN"));

    // Query provider truth resolves UNKNOWN -> SUCCEEDED
    WithdrawOrderService.WithdrawOrderView reconciled =
        service.reconcileUnknown(100L, unknown.id(), unknown.version());
    assertEquals("SUCCEEDED", reconciled.status());
    assertEquals("ALI-TB-999", reconciled.providerBillNo());

    // 4. TENANT_DIRECT missing credential_ref fails closed (503)
    WithdrawOrderService.WithdrawOrderView noCred = service.createWithdrawRequest(
        100L, 5004L,
        new WithdrawOrderService.CreateWithdrawCmd(
            "WD-NOCRED", "TECHNICIAN_COMMISSION", 802L, "WECHAT_TRANSFER",
            "TENANT_DIRECT", "", new BigDecimal("100.00"), "CNY",
            "赵师傅", "wx-openid-5678", null, null));
    BusinessException credErr = assertThrows(BusinessException.class, () ->
        service.approveAndDispatch(100L, noCred.id(), noCred.version(), 9001L, "wx-openid-5678"));
    assertEquals(503, credErr.error().httpStatus());
    WithdrawOrderService.WithdrawOrderView afterNoCred = service.listAllWithdraws(100L, null, 20).stream()
        .filter(w -> w.id() == noCred.id())
        .findFirst()
        .orElseThrow();
    assertEquals("FROZEN", afterNoCred.status());

    // 5. Scheduled UNKNOWN batch job resolves stale UNKNOWN rows cleanly without blind retry
    WithdrawOrderService.WithdrawOrderView aliBatch = service.createWithdrawRequest(
        100L, 5005L,
        new WithdrawOrderService.CreateWithdrawCmd(
            "WD-ALI-BATCH", "OWNER_SETTLEMENT", 902L, "ALIPAY_TRANSFER",
            "TENANT_DIRECT", "secret://t100/alipay", new BigDecimal("800.00"), "CNY",
            "王业主", "wang@example.com", null, null));
    service.approveAndDispatch(100L, aliBatch.id(), aliBatch.version(), 9001L, "wang@example.com");
    assertEquals(1, service.reconcileUnknownWithdrawsBatch(10));
    assertEquals(0, service.reconcileUnknownWithdrawsBatch(10));
  }

  @Test
  void confirmBankReceiptEnforcesSodAndEnqueuesWithdrawSucceededOutbox() throws Exception {
    JdbcDataSource ds = createDs();
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTs(int scale) { return new java.sql.Timestamp(System.currentTimeMillis()); }'");
      st.execute("CREATE TABLE mq_outbox ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, event_id VARCHAR(64) NOT NULL, "
          + "aggregate_type VARCHAR(64) NOT NULL, aggregate_id VARCHAR(64) NOT NULL, "
          + "aggregate_version BIGINT NOT NULL, event_type VARCHAR(128) NOT NULL, "
          + "event_version VARCHAR(16) NOT NULL, payload CLOB NOT NULL, "
          + "status VARCHAR(32) NOT NULL, retry_count INT NOT NULL DEFAULT 0, "
          + "next_retry_at TIMESTAMP NULL, claim_token VARCHAR(64) NULL, "
          + "claimed_at TIMESTAMP NULL, lease_until TIMESTAMP NULL, last_error VARCHAR(1024) NULL, "
          + "created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NULL)");
    }
    SqlSessionFactory factory = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(WithdrawOrderMapper.class), List.of("mapper/WithdrawOrderMapper.xml"));
    Clock clock = Clock.fixed(Instant.parse("2026-12-29T12:00:00Z"), ZoneOffset.UTC);
    WithdrawOrderService service = new WithdrawOrderService(
        factory, new AtomicLong(2000L)::incrementAndGet, clock, List.of(new BankFallbackPayoutAdapter()));
    java.lang.reflect.Method m = InternalEventContext.class.getDeclaredMethod("provider", String.class);
    m.setAccessible(true);
    InternalEventContext.Provider provider = (InternalEventContext.Provider) m.invoke(null, "alop-payment");
    service.setOutboxSupport(new JdbcOutboxStore(), provider);

    WithdrawOrderService.WithdrawOrderView order = service.createWithdrawRequest(
        100L, 1001L,
        new WithdrawOrderService.CreateWithdrawCmd(
            "AP-WD-991", "OWNER_SETTLEMENT", 991L, "BANK_FALLBACK",
            "TENANT_DIRECT", "secret://t100/bank", new BigDecimal("12000.00"), "CNY",
            "阳光业主", "6222020200008888", "中国工商银行", null));
    assertEquals("PENDING_REVIEW", order.status());

    // Self-approval blocked by SoD (403)
    BusinessException sod = assertThrows(BusinessException.class, () ->
        service.confirmBankReceipt(100L, order.id(), order.version(), 1001L, "BANK-RCP-001", "self"));
    assertEquals(403, sod.error().httpStatus());

    // Distinct reviewer confirms with bank receipt -> SUCCEEDED + mq_outbox event
    WithdrawOrderService.WithdrawOrderView settled =
        service.confirmBankReceipt(100L, order.id(), order.version(), 1003L, "BANK-RCP-001", "verified slip");
    assertEquals("SUCCEEDED", settled.status());
    assertEquals("BANK-RCP-001", settled.providerBillNo());
    assertEquals(1003L, settled.reviewedBy());

    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement();
         var rs = st.executeQuery("SELECT event_type, payload FROM mq_outbox WHERE tenant_id = 100")) {
      assertTrue(rs.next());
      assertEquals("payment.withdraw.succeeded.v1", rs.getString(1));
      assertTrue(rs.getString(2).contains("\"sourceType\":\"OWNER_SETTLEMENT\""));
      assertTrue(rs.getString(2).contains("\"sourceId\":991"));
      assertTrue(rs.getString(2).contains("\"providerBillNo\":\"BANK-RCP-001\""));
    }
  }
}
