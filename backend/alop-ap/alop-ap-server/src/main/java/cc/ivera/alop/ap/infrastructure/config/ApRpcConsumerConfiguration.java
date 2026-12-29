package cc.ivera.alop.ap.infrastructure.config;

import cc.ivera.alop.ap.application.service.PaymentWithdrawBridgePort;
import cc.ivera.alop.ap.infrastructure.integration.DubboPaymentWithdrawBridgeAdapter;
import cc.ivera.alop.payment.api.rpc.PaymentInternalRpcService;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "alop.rpc", name = "enabled", havingValue = "true")
public class ApRpcConsumerConfiguration {

  @DubboReference(version = "1.0.0", group = "alop", retries = 0, timeout = 3000, check = false)
  private PaymentInternalRpcService paymentInternalRpcService;

  @Bean
  PaymentWithdrawBridgePort dubboPaymentWithdrawBridgePort() {
    return new DubboPaymentWithdrawBridgeAdapter(paymentInternalRpcService);
  }
}
