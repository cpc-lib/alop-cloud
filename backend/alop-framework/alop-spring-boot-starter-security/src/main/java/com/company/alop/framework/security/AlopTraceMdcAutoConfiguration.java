package com.company.alop.framework.security;

import io.micrometer.tracing.Tracer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;

/**
 * Auto-registers {@link DownstreamTraceMdcFilter} on all Servlet downstream services
 * independently of whether JWT JWKS properties are configured (e.g. local/test profiles).
 */
@AutoConfiguration
@ConditionalOnClass(FilterRegistrationBean.class)
@ConditionalOnProperty(prefix = "alop.observability.mdc", name = "enabled", havingValue = "true", matchIfMissing = true)
public class AlopTraceMdcAutoConfiguration {

  @Bean
  @ConditionalOnMissingBean(DownstreamTraceMdcFilter.class)
  DownstreamTraceMdcFilter downstreamTraceMdcFilter(ObjectProvider<Tracer> tracerProvider) {
    return new DownstreamTraceMdcFilter(tracerProvider.getIfAvailable());
  }

  @Bean
  @ConditionalOnMissingBean(name = "downstreamTraceMdcFilterRegistration")
  FilterRegistrationBean<DownstreamTraceMdcFilter> downstreamTraceMdcFilterRegistration(
      DownstreamTraceMdcFilter filter) {
    FilterRegistrationBean<DownstreamTraceMdcFilter> reg = new FilterRegistrationBean<>(filter);
    reg.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
    reg.addUrlPatterns("/*");
    return reg;
  }
}
