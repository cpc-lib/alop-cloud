package cc.ivera.alop.payment.infrastructure.config;

import cc.ivera.alop.finance.api.rpc.FinanceInternalRpcService;
import cc.ivera.alop.framework.common.workflow.WorkflowApprovalPort;
import cc.ivera.alop.framework.rpc.workflow.DubboWorkflowApprovalAdapter;
import cc.ivera.alop.payment.application.saga.FinanceRefundReservationPort;
import cc.ivera.alop.payment.application.service.DepositWithdrawSyncPort;
import cc.ivera.alop.payment.infrastructure.client.DubboFinanceRefundReservationClient;
import cc.ivera.alop.payment.infrastructure.integration.DubboDepositWithdrawSyncAdapter;
import cc.ivera.alop.workflow.api.rpc.WorkflowApprovalRpcService;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "alop.rpc", name = "enabled", havingValue = "true")
public class PaymentRpcConsumerConfiguration {

  @DubboReference(version = "1.0.0", group = "alop", retries = 0, timeout = 3000, check = false)
  private FinanceInternalRpcService financeInternalRpcService;

  @DubboReference(version = "1.0.0", group = "alop", retries = 0, timeout = 3000, check = false)
  private WorkflowApprovalRpcService workflowApprovalRpcService;

  @Bean
  DepositWithdrawSyncPort dubboDepositWithdrawSyncPort() {
    return new DubboDepositWithdrawSyncAdapter(financeInternalRpcService);
  }

  @Bean
  FinanceRefundReservationPort dubboFinanceRefundReservationPort() {
    return new DubboFinanceRefundReservationClient(financeInternalRpcService);
  }

  @Bean
  WorkflowApprovalPort dubboWorkflowApprovalPort() {
    return new DubboWorkflowApprovalAdapter(workflowApprovalRpcService);
  }
}
