package cc.ivera.alop.iam.infrastructure.config;

import cc.ivera.alop.iam.application.service.SupportSessionStore;
import cc.ivera.alop.iam.application.service.TenantDirectoryClient;
import cc.ivera.alop.iam.infrastructure.client.DubboTenantDirectoryClient;
import cc.ivera.alop.iam.infrastructure.client.DubboTenantSupportSessionStore;
import cc.ivera.alop.tenant.api.rpc.TenantInternalRpcService;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires Dubbo 3 Triple consumers for {@code alop-iam -> alop-tenant} directory batch queries and
 * support-session persistence when {@code alop.rpc.enabled=true}.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "alop.rpc", name = "enabled", havingValue = "true")
public class IamRpcConsumerConfiguration {

  @DubboReference(version = "1.0.0", group = "alop", retries = 0, timeout = 2000, check = false)
  private TenantInternalRpcService tenantInternalRpcService;

  @Bean
  TenantDirectoryClient dubboTenantDirectoryClient() {
    return new DubboTenantDirectoryClient(tenantInternalRpcService);
  }

  @Bean
  SupportSessionStore dubboSupportSessionStore() {
    return new DubboTenantSupportSessionStore(tenantInternalRpcService);
  }
}
