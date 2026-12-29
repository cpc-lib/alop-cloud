package cc.ivera.alop.operations.infrastructure.config;

import cc.ivera.alop.framework.common.workflow.WorkflowApprovalPort;
import cc.ivera.alop.operations.infrastructure.integration.DubboWorkflowApprovalAdapter;
import cc.ivera.alop.workflow.api.rpc.WorkflowApprovalRpcService;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "alop.rpc", name = "enabled", havingValue = "true")
public class OperationsRpcConsumerConfiguration {

  @DubboReference(version = "1.0.0", group = "alop", retries = 0, timeout = 3000, check = false)
  private WorkflowApprovalRpcService workflowApprovalRpcService;

  @Bean
  WorkflowApprovalPort dubboWorkflowApprovalPort() {
    return new DubboWorkflowApprovalAdapter(workflowApprovalRpcService);
  }
}
