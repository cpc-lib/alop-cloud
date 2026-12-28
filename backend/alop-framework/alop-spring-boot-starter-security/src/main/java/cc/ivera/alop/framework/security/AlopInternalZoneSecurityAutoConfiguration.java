package cc.ivera.alop.framework.security;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

/**
 * Wires {@link InternalZoneGuardFilter} for the {@code /internal/**} zone.
 *
 * <p>The bean is always created (so configuration mistakes fail fast at startup), but it enforces
 * nothing until {@code alop.security.internal.enabled=true}. Services opt in one by one.
 */
@AutoConfiguration
@ConditionalOnClass(FilterRegistrationBean.class)
@EnableConfigurationProperties(InternalZoneSecurityProperties.class)
public class AlopInternalZoneSecurityAutoConfiguration {

  static final String INTERNAL_TOKEN_PROPERTY = "alop.internal.auth-token";

  @Bean
  @ConditionalOnMissingBean(InternalZoneSecurityProperties.class)
  InternalZoneSecurityProperties internalZoneSecurityProperties() {
    return new InternalZoneSecurityProperties();
  }

  @Bean
  @ConditionalOnMissingBean(InternalZoneGuardFilter.class)
  InternalZoneGuardFilter internalZoneGuardFilter(
      InternalZoneSecurityProperties properties, Environment environment) {
    if (!properties.hasToken()) {
      // 与既有内部客户端共用 alop.internal.auth-token，避免守卫与客户端使用两套秘钥
      String sharedToken = environment.getProperty(INTERNAL_TOKEN_PROPERTY, "");
      if (sharedToken != null && !sharedToken.isBlank()) {
        properties.setToken(sharedToken);
      }
    }
    return new InternalZoneGuardFilter(properties);
  }

  @Bean
  @ConditionalOnProperty(
      prefix = "alop.security.internal", name = "enabled", havingValue = "true")
  FilterRegistrationBean<InternalZoneGuardFilter> internalZoneGuardFilterRegistration(
      InternalZoneGuardFilter filter) {
    FilterRegistrationBean<InternalZoneGuardFilter> reg = new FilterRegistrationBean<>(filter);
    reg.setOrder(filter.getOrder());
    reg.addUrlPatterns("/*");
    return reg;
  }
}
