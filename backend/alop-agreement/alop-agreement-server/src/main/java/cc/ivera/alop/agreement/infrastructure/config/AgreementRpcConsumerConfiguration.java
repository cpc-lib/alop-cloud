package cc.ivera.alop.agreement.infrastructure.config;

import cc.ivera.alop.agreement.application.saga.ReservationCommitPort;
import cc.ivera.alop.agreement.application.service.FinanceCloseReadinessPort;
import cc.ivera.alop.agreement.infrastructure.client.DubboFinanceCloseReadinessAdapter;
import cc.ivera.alop.agreement.infrastructure.client.DubboReservationCommitClient;
import cc.ivera.alop.finance.api.rpc.FinanceInternalRpcService;
import cc.ivera.alop.framework.common.workflow.WorkflowApprovalPort;
import cc.ivera.alop.framework.rpc.workflow.DubboWorkflowApprovalAdapter;
import cc.ivera.alop.reservation.api.rpc.ReservationCommitRpcService;
import cc.ivera.alop.workflow.api.rpc.WorkflowApprovalRpcService;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "alop.rpc", name = "enabled", havingValue = "true")
public class AgreementRpcConsumerConfiguration {

  @DubboReference(version = "1.0.0", group = "alop", retries = 0, timeout = 3000, check = false)
  private FinanceInternalRpcService financeInternalRpcService;

  @DubboReference(version = "1.0.0", group = "alop", retries = 0, timeout = 3000, check = false)
  private ReservationCommitRpcService reservationCommitRpcService;

  @DubboReference(version = "1.0.0", group = "alop", retries = 0, timeout = 3000, check = false)
  private WorkflowApprovalRpcService workflowApprovalRpcService;

  @Bean
  FinanceCloseReadinessPort dubboFinanceCloseReadinessPort() {
    return new DubboFinanceCloseReadinessAdapter(financeInternalRpcService);
  }

  @Bean
  ReservationCommitPort dubboReservationCommitPort() {
    return new DubboReservationCommitClient(reservationCommitRpcService);
  }

  @Bean
  WorkflowApprovalPort dubboWorkflowApprovalPort() {
    return new DubboWorkflowApprovalAdapter(workflowApprovalRpcService);
  }
}
