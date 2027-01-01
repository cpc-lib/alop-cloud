package cc.ivera.alop.tenant.infrastructure.config;

import cc.ivera.alop.framework.common.rpc.TenantTerminationReadinessRpcService;
import cc.ivera.alop.iam.api.rpc.IamPlatformRpcService;
import cc.ivera.alop.tenant.application.port.TenantTerminationReadinessPort;
import cc.ivera.alop.tenant.application.security.PlatformAuthorizationPort;
import cc.ivera.alop.tenant.infrastructure.security.DubboCompositeTenantTerminationReadinessChecker;
import cc.ivera.alop.tenant.infrastructure.security.DubboIamPlatformAuthorizationAdapter;
import java.util.List;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires Dubbo 3 Triple consumers for {@code alop-tenant}:
 * <ul>
 *   <li>{@code alop-tenant -> alop-iam} platform RBAC authorization</li>
 *   <li>{@code alop-tenant -> 8 domains} tenant termination readiness fan-out</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "alop.rpc", name = "enabled", havingValue = "true")
public class TenantRpcConsumerConfiguration {

  @DubboReference(version = "1.0.0", group = "alop", retries = 0, timeout = 2000, check = false)
  private IamPlatformRpcService iamPlatformRpcService;

  @DubboReference(
      version = "1.0.0",
      group = TenantTerminationReadinessRpcService.GROUP_AGREEMENT,
      retries = 0,
      timeout = 2000,
      check = false)
  private TenantTerminationReadinessRpcService agreementReadinessRpc;

  @DubboReference(
      version = "1.0.0",
      group = TenantTerminationReadinessRpcService.GROUP_BILLING,
      retries = 0,
      timeout = 2000,
      check = false)
  private TenantTerminationReadinessRpcService billingReadinessRpc;

  @DubboReference(
      version = "1.0.0",
      group = TenantTerminationReadinessRpcService.GROUP_TAX,
      retries = 0,
      timeout = 2000,
      check = false)
  private TenantTerminationReadinessRpcService taxReadinessRpc;

  @DubboReference(
      version = "1.0.0",
      group = TenantTerminationReadinessRpcService.GROUP_PAYMENT,
      retries = 0,
      timeout = 2000,
      check = false)
  private TenantTerminationReadinessRpcService paymentReadinessRpc;

  @DubboReference(
      version = "1.0.0",
      group = TenantTerminationReadinessRpcService.GROUP_FINANCE,
      retries = 0,
      timeout = 2000,
      check = false)
  private TenantTerminationReadinessRpcService financeReadinessRpc;

  @DubboReference(
      version = "1.0.0",
      group = TenantTerminationReadinessRpcService.GROUP_INVOICE,
      retries = 0,
      timeout = 2000,
      check = false)
  private TenantTerminationReadinessRpcService invoiceReadinessRpc;

  @DubboReference(
      version = "1.0.0",
      group = TenantTerminationReadinessRpcService.GROUP_AP,
      retries = 0,
      timeout = 2000,
      check = false)
  private TenantTerminationReadinessRpcService apReadinessRpc;

  @DubboReference(
      version = "1.0.0",
      group = TenantTerminationReadinessRpcService.GROUP_OWNER_SETTLEMENT,
      retries = 0,
      timeout = 2000,
      check = false)
  private TenantTerminationReadinessRpcService ownerSettlementReadinessRpc;

  @Bean
  PlatformAuthorizationPort dubboPlatformAuthorizationPort() {
    return new DubboIamPlatformAuthorizationAdapter(iamPlatformRpcService);
  }

  @Bean
  TenantTerminationReadinessPort dubboTenantTerminationReadinessPort() {
    return new DubboCompositeTenantTerminationReadinessChecker(
        List.of(
            agreementReadinessRpc,
            billingReadinessRpc,
            taxReadinessRpc,
            paymentReadinessRpc,
            financeReadinessRpc,
            invoiceReadinessRpc,
            apReadinessRpc,
            ownerSettlementReadinessRpc));
  }
}
