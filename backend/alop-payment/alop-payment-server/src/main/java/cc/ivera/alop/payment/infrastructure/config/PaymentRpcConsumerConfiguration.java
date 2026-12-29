package cc.ivera.alop.payment.infrastructure.config;

import cc.ivera.alop.finance.api.rpc.FinanceInternalRpcService;
import cc.ivera.alop.payment.application.service.DepositWithdrawSyncPort;
import cc.ivera.alop.payment.infrastructure.integration.DubboDepositWithdrawSyncAdapter;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "alop.rpc", name = "enabled", havingValue = "true")
public class PaymentRpcConsumerConfiguration {

  @DubboReference(version = "1.0.0", group = "alop", retries = 0, timeout = 3000, check = false)
  private FinanceInternalRpcService financeInternalRpcService;

  @Bean
  DepositWithdrawSyncPort dubboDepositWithdrawSyncPort() {
    return new DubboDepositWithdrawSyncAdapter(financeInternalRpcService);
  }
}
