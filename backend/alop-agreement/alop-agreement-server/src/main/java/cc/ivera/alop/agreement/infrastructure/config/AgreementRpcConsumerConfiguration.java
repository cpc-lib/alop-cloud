package cc.ivera.alop.agreement.infrastructure.config;

import cc.ivera.alop.agreement.application.service.FinanceCloseReadinessPort;
import cc.ivera.alop.agreement.infrastructure.client.DubboFinanceCloseReadinessAdapter;
import cc.ivera.alop.finance.api.rpc.FinanceInternalRpcService;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "alop.rpc", name = "enabled", havingValue = "true")
public class AgreementRpcConsumerConfiguration {

  @DubboReference(version = "1.0.0", group = "alop", retries = 0, timeout = 3000, check = false)
  private FinanceInternalRpcService financeInternalRpcService;

  @Bean
  FinanceCloseReadinessPort dubboFinanceCloseReadinessPort() {
    return new DubboFinanceCloseReadinessAdapter(financeInternalRpcService);
  }
}
