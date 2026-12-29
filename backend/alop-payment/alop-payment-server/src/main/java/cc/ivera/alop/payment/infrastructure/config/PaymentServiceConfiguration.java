package cc.ivera.alop.payment.infrastructure.config;

import cc.ivera.alop.framework.audit.JdbcAuditLogWriter;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.common.workflow.HttpWorkflowApprovalAdapter;
import cc.ivera.alop.framework.common.workflow.WorkflowApprovalPort;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import cc.ivera.alop.payment.application.service.DepositWithdrawSyncPort;
import cc.ivera.alop.payment.application.service.PaymentLifecycleService;
import cc.ivera.alop.payment.application.service.PaymentService;
import cc.ivera.alop.payment.application.service.WithdrawOrderService;
import cc.ivera.alop.payment.infrastructure.integration.HttpDepositWithdrawSyncAdapter;
import cc.ivera.alop.payment.infrastructure.payout.AlipayUniTransferAdapter;
import cc.ivera.alop.payment.infrastructure.payout.BankFallbackPayoutAdapter;
import cc.ivera.alop.payment.infrastructure.payout.WechatV3TransferBillAdapter;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("cc.ivera.alop.payment.infrastructure.persistence.mapper")
public class PaymentServiceConfiguration {

  @Bean
  JdbcOutboxStore paymentOutboxStore() {
    return new JdbcOutboxStore();
  }

  @Bean
  SnowflakeIdGenerator paymentIdGenerator(@Value("${alop.payment.worker-id:11}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  PaymentService paymentService(SqlSessionFactory sqlSessionFactory, SnowflakeIdGenerator ids) {
    return new PaymentService(sqlSessionFactory, ids::nextId, Clock.systemUTC());
  }

  @Bean
  JdbcAuditLogWriter paymentAuditLogWriter(SnowflakeIdGenerator ids) {
    return new JdbcAuditLogWriter(ids::nextId);
  }

  @Bean
  PaymentLifecycleService paymentLifecycleService(
      SqlSessionFactory sqlSessionFactory,
      SnowflakeIdGenerator ids,
      JdbcOutboxStore outboxStore,
      ObjectProvider<InternalEventContext.Provider> internalContextProvider,
      JdbcAuditLogWriter paymentAuditLogWriter) {
    return new PaymentLifecycleService(
        sqlSessionFactory,
        ids::nextId,
        Clock.systemUTC(),
        outboxStore,
        internalContextProvider.getIfAvailable(),
        paymentAuditLogWriter);
  }

  @Bean
  WithdrawOrderService withdrawOrderService(
      SqlSessionFactory sqlSessionFactory,
      SnowflakeIdGenerator ids,
      JdbcOutboxStore outboxStore,
      ObjectProvider<InternalEventContext.Provider> internalContextProvider,
      ObjectProvider<DepositWithdrawSyncPort> rpcDepositWithdrawSyncPortProvider,
      ObjectProvider<WorkflowApprovalPort> rpcWorkflowApprovalPortProvider,
      @Value("${alop.finance.internal-base-url:}") String financeBaseUrl,
      @Value("${alop.payment.withdraw-approval-gate.enabled:false}") boolean withdrawApprovalGateEnabled,
      @Value("${alop.payment.withdraw-approval-gate.threshold:5000.00}") BigDecimal withdrawApprovalThreshold,
      @Value("${alop.workflow.internal-base-url:http://alop-workflow:48104}") String workflowBaseUrl,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    WithdrawOrderService svc = new WithdrawOrderService(
        sqlSessionFactory,
        ids::nextId,
        Clock.systemUTC(),
        List.of(
            WechatV3TransferBillAdapter.failClosed("WECHAT_REFUND"),
            WechatV3TransferBillAdapter.failClosed("WECHAT_TRANSFER"),
            AlipayUniTransferAdapter.failClosed("ALIPAY_REFUND"),
            AlipayUniTransferAdapter.failClosed("ALIPAY_TRANSFER"),
            new BankFallbackPayoutAdapter()));
    svc.setOutboxSupport(outboxStore, internalContextProvider.getIfAvailable());
    DepositWithdrawSyncPort rpcPort = rpcDepositWithdrawSyncPortProvider.getIfAvailable();
    svc.setDepositWithdrawSyncPort(
        rpcPort != null ? rpcPort : new HttpDepositWithdrawSyncAdapter(financeBaseUrl, internalAuthToken));
    if (withdrawApprovalGateEnabled) {
      WorkflowApprovalPort wfPort = rpcWorkflowApprovalPortProvider.getIfAvailable();
      svc.setWorkflowApprovalGate(
          wfPort != null ? wfPort : new HttpWorkflowApprovalAdapter(workflowBaseUrl, internalAuthToken),
          withdrawApprovalThreshold);
    }
    return svc;
  }
}
