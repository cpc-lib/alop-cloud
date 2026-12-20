package com.company.alop.iam.infrastructure.config;

import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.iam.application.service.ExternalIdentityBindingResolver;
import com.company.alop.iam.application.service.MiniAppOAuthPort;
import com.company.alop.iam.infrastructure.integration.AlipayMiniAppOAuthAdapter;
import com.company.alop.iam.infrastructure.integration.WechatMiniAppOAuthAdapter;
import com.company.alop.iam.infrastructure.persistence.repository.JdbcExternalIdentityBindingResolver;
import java.time.Clock;
import java.time.Duration;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Pluggable Spring wiring for {@link MiniAppOAuthPort}.
 * Defaults to fail-closed {@link MiniAppOAuthPort#unconfigured()} unless {@code alop.security.oauth.provider}
 * selects {@code wechat} or {@code alipay} (or a custom {@link MiniAppOAuthPort} bean is provided).
 */
@Configuration(proxyBeanMethods = false)
public class MiniAppOAuthConfiguration {

  @Bean
  @ConditionalOnMissingBean(ExternalIdentityBindingResolver.class)
  ExternalIdentityBindingResolver externalIdentityBindingResolver(
      ObjectProvider<DataSource> dataSourceProvider,
      @Value("${alop.iam.worker-id:23}") long workerId) {
    DataSource ds = dataSourceProvider.getIfAvailable();
    if (ds == null) {
      return ExternalIdentityBindingResolver.unbound();
    }
    return new JdbcExternalIdentityBindingResolver(
        ds, new SnowflakeIdGenerator(workerId)::nextId, Clock.systemUTC());
  }

  @Bean
  @ConditionalOnMissingBean(MiniAppOAuthPort.class)
  MiniAppOAuthPort miniAppOAuthPort(
      @Value("${alop.security.oauth.provider:none}") String provider,
      @Value("${alop.security.oauth.wechat.endpoint:" + WechatMiniAppOAuthAdapter.DEFAULT_ENDPOINT + "}") String wechatEndpoint,
      @Value("${alop.security.oauth.wechat.app-id:}") String wechatAppId,
      @Value("${alop.security.oauth.wechat.app-secret:}") String wechatAppSecret,
      @Value("${alop.security.oauth.wechat.timeout:2s}") Duration wechatTimeout,
      @Value("${alop.security.oauth.alipay.gateway-url:" + AlipayMiniAppOAuthAdapter.DEFAULT_GATEWAY + "}") String alipayGatewayUrl,
      @Value("${alop.security.oauth.alipay.app-id:}") String alipayAppId,
      @Value("${alop.security.oauth.alipay.private-key:}") String alipayPrivateKey,
      @Value("${alop.security.oauth.alipay.public-key:}") String alipayPublicKey,
      @Value("${alop.security.oauth.alipay.timeout:2s}") Duration alipayTimeout,
      ExternalIdentityBindingResolver bindingResolver) {
    String norm = provider == null ? "none" : provider.trim().toLowerCase();
    return switch (norm) {
      case "wechat" -> new WechatMiniAppOAuthAdapter(
          wechatEndpoint, wechatAppId, wechatAppSecret, wechatTimeout, bindingResolver);
      case "alipay" -> new AlipayMiniAppOAuthAdapter(
          alipayGatewayUrl, alipayAppId, alipayPrivateKey, alipayPublicKey, alipayTimeout,
          Clock.systemUTC(), bindingResolver);
      default -> MiniAppOAuthPort.unconfigured();
    };
  }
}
