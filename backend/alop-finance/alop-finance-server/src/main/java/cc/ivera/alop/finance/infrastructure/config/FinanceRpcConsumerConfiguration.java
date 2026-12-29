package cc.ivera.alop.finance.infrastructure.config;

import cc.ivera.alop.finance.application.saga.PaymentRefundPort;
import cc.ivera.alop.finance.application.service.FinancePaymentWithdrawPort;
import cc.ivera.alop.finance.infrastructure.client.DubboPaymentRefundClient;
import cc.ivera.alop.finance.infrastructure.integration.DubboFinancePaymentWithdrawAdapter;
import cc.ivera.alop.framework.common.workflow.WorkflowApprovalPort;
import cc.ivera.alop.framework.rpc.workflow.DubboWorkflowApprovalAdapter;
import cc.ivera.alop.payment.api.rpc.PaymentInternalRpcService;
import cc.ivera.alop.workflow.api.rpc.WorkflowApprovalRpcService;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "alop.rpc", name = "enabled", havingValue = "true")
public class FinanceRpcConsumerConfiguration {

  @DubboReference(version = "1.0.0", group = "alop", retries = 0, timeout = 3000, check = false)
  private PaymentInternalRpcService paymentInternalRpcService;

  @DubboReference(version = "1.0.0", group = "alop", retries = 0, timeout = 3000, check = false)
  private WorkflowApprovalRpcService workflowApprovalRpcService;

  @Bean
  PaymentRefundPort dubboPaymentRefundPort() {
    return new DubboPaymentRefundClient(paymentInternalRpcService);
  }

  @Bean
  FinancePaymentWithdrawPort dubboFinancePaymentWithdrawPort() {
    return new DubboFinancePaymentWithdrawAdapter(paymentInternalRpcService);
  }

  @Bean
  WorkflowApprovalPort dubboWorkflowApprovalPort() {
    return new DubboWorkflowApprovalAdapter(workflowApprovalRpcService);
  }
}
