package com.company.alop.iam.infrastructure.config;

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
 * Opt-in X.509/SPIFFE caller allowlist isolation for {@code alop-iam} (:48101).
 * Enable in production once each calling service presents a distinct client certificate CN/SAN.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "alop.security.mtls", name = "enforce-caller-allowlist", havingValue = "true")
public class IamMtlsCallerPolicyConfiguration {

  @Bean
  FilterRegistrationBean<MtlsCallerAllowlistFilter> iamMtlsCallerAllowlistFilter(
      @Value("${alop.security.mtls.gateway-identity:alop-gateway}") String gatewayId,
      @Value("${alop.security.mtls.tenant-identity:alop-tenant}") String tenantId) {
    MtlsCallerAllowlistFilter filter = new MtlsCallerAllowlistFilter(List.of(
        new PathRule("/internal/iam/v1/membership/", Set.of(gatewayId)),
        new PathRule("/internal/iam/v1/platform/", Set.of(tenantId)),
        new PathRule("/api/platform/", Set.of(gatewayId))));
    FilterRegistrationBean<MtlsCallerAllowlistFilter> reg = new FilterRegistrationBean<>(filter);
    reg.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
    return reg;
  }
}
