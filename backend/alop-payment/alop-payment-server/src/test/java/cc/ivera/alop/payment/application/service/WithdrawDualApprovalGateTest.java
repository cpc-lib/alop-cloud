package cc.ivera.alop.payment.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.workflow.WorkflowApprovalPort;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.payment.infrastructure.payout.PayoutChannelPort;
import cc.ivera.alop.payment.infrastructure.persistence.mapper.WithdrawOrderMapper;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class WithdrawDualApprovalGateTest {

  @Test
  void enforcesDualControlAndWorkflowApprovalForHighValueWithdraw() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:wd_dual_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("""
          CREATE TABLE withdraw_order (
            id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, withdraw_no VARCHAR(64) NOT NULL,
            applicant_user_id BIGINT NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT NOT NULL,
            channel VARCHAR(32) NOT NULL, merchant_mode VARCHAR(32) NOT NULL, credential_ref VARCHAR(128),
            amount DECIMAL(18,2) NOT NULL, currency CHAR(3) NOT NULL,
            payee_name VARCHAR(64), payee_account_masked VARCHAR(64), payee_bank_name VARCHAR(64),
            original_payment_no VARCHAR(64), status VARCHAR(32) NOT NULL,
            provider_bill_no VARCHAR(128), fail_reason VARCHAR(512),
            reviewed_by BIGINT, reviewed_at TIMESTAMP, finished_at TIMESTAMP,
            version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL
          )
          """);
    }

    PayoutChannelPort fakeAdapter = new PayoutChannelPort() {
      @Override
      public String channel() { return "WECHAT_TRANSFER"; }

      @Override
      public PayoutResult submit(PayoutRequest request) {
        return new PayoutResult("SUCCEEDED", "WX-BILL-999", null);
      }

      @Override
      public PayoutResult queryStatus(String withdrawNo, String merchantMode, String credentialRef) {
        return new PayoutResult("SUCCEEDED", "WX-BILL-999", null);
      }
    };

    SqlSessionFactory factory = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(WithdrawOrderMapper.class), List.of("mapper/WithdrawOrderMapper.xml"));
    WithdrawOrderService svc = new WithdrawOrderService(
        factory, new AtomicLong(100L)::incrementAndGet, Clock.systemUTC(),
        List.of(fakeAdapter));

    AtomicInteger started = new AtomicInteger();
    AtomicInteger approvedFlag = new AtomicInteger();
    svc.setWorkflowApprovalGate(new WorkflowApprovalPort() {
      @Override
      public ApprovalSnapshot startApproval(StartApprovalRequest req) {
        assertEquals("withdraw-dual-approval", req.processKey());
        assertEquals("HIGH", req.amountLevel());
        started.incrementAndGet();
        return new ApprovalSnapshot(1L, "wf-100-1", req.processKey(), "RUNNING", 2L);
      }

      @Override
      public Optional<ApprovalSnapshot> findApproval(long tenantId, String businessType, long businessId) {
        if (approvedFlag.get() == 0) return Optional.empty();
        return Optional.of(new ApprovalSnapshot(1L, "wf-100-1", "withdraw-dual-approval", "APPROVED", 2L));
      }
    }, new BigDecimal("5000.00"));

    var order = svc.createWithdrawRequest(100L, 1001L, new WithdrawOrderService.CreateWithdrawCmd(
        "WD-HIGH-1", "DEPOSIT_REFUND", 501L, "WECHAT_TRANSFER", "TENANT_DIRECT", "vault://wx",
        new BigDecimal("6000.00"), "CNY", "Alice", "6222000011112222", null, null));

    // 1. Self-approval blocked (403)
    BusinessException selfEx = assertThrows(BusinessException.class,
        () -> svc.approveAndDispatch(100L, order.id(), 0, 1001L, "6222000011112222"));
    assertEquals("WITHDRAW_SELF_APPROVAL_FORBIDDEN", selfEx.error().code());

    // 2. Different reviewer without workflow approval -> auto-starts workflow & blocks (409)
    BusinessException pendingEx = assertThrows(BusinessException.class,
        () -> svc.approveAndDispatch(100L, order.id(), 0, 1002L, "6222000011112222"));
    assertEquals("WITHDRAW_APPROVAL_PENDING", pendingEx.error().code());
    assertEquals(1, started.get());

    // 3. Once workflow is APPROVED -> payout dispatches cleanly
    approvedFlag.set(1);
    var dispatched = svc.approveAndDispatch(100L, order.id(), 0, 1002L, "6222000011112222");
    assertEquals("SUCCEEDED", dispatched.status());
  }
}
