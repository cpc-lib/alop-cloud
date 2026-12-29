package cc.ivera.alop.invoice.infrastructure.config;

import cc.ivera.alop.finance.api.rpc.FinanceInternalRpcService;
import cc.ivera.alop.invoice.application.service.InvoiceQuotaReservationPort;
import cc.ivera.alop.invoice.infrastructure.integration.DubboFinanceInvoiceQuotaAdapter;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "alop.rpc", name = "enabled", havingValue = "true")
public class InvoiceRpcConsumerConfiguration {

  @DubboReference(version = "1.0.0", group = "alop", retries = 0, timeout = 3000, check = false)
  private FinanceInternalRpcService financeInternalRpcService;

  @Bean
  InvoiceQuotaReservationPort dubboInvoiceQuotaReservationPort() {
    return new DubboFinanceInvoiceQuotaAdapter(financeInternalRpcService);
  }
}
