package com.company.alop.tenant.infrastructure.config;

import com.company.alop.framework.security.MtlsCallerAllowlistFilter;
import com.company.alop.framework.security.MtlsCallerAllowlistFilter.PathRule;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/**
 * Opt-in X.509/SPIFFE caller allowlist isolation for {@code alop-tenant} (:48100).
 * Enable in production once each calling service presents a distinct client certificate CN/SAN.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "alop.security.mtls", name = "enforce-caller-allowlist", havingValue = "true")
public class TenantMtlsCallerPolicyConfiguration {

  @Bean
  FilterRegistrationBean<MtlsCallerAllowlistFilter> tenantMtlsCallerAllowlistFilter(
      @Value("${alop.security.mtls.gateway-identity:alop-gateway}") String gatewayId,
      @Value("${alop.security.mtls.iam-identity:alop-iam}") String iamId) {
    MtlsCallerAllowlistFilter filter = new MtlsCallerAllowlistFilter(List.of(
        new PathRule("/internal/tenant/v1/admission/", Set.of(gatewayId)),
        new PathRule("/internal/tenant/v1/directory/", Set.of(iamId)),
        new PathRule("/internal/tenant/v1/support-sessions", Set.of(iamId)),
        new PathRule("/api/platform/", Set.of(gatewayId))));
    FilterRegistrationBean<MtlsCallerAllowlistFilter> reg = new FilterRegistrationBean<>(filter);
    reg.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
    return reg;
  }
}
