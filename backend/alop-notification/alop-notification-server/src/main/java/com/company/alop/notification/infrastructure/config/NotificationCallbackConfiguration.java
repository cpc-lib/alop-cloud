package com.company.alop.notification.infrastructure.config;

import com.company.alop.framework.redis.RedisCallbackReplayGuard;
import com.company.alop.framework.security.CallbackReplayGuard;
import com.company.alop.framework.security.CallbackSecretResolver;
import com.company.alop.framework.security.InMemoryCallbackReplayGuard;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Configures callback nonce replay guard and dual-secret {@code keyId} resolver for {@code alop-notification}.
 * Set {@code alop.notification.callback.replay-store=redis} in multi-replica deployments.
 */
@Configuration(proxyBeanMethods = false)
public class NotificationCallbackConfiguration {

  @Bean
  CallbackSecretResolver notificationCallbackSecretResolver(
      @Value("${alop.notification.callback.secret:}") String activeSecret,
      @Value("${alop.notification.callback.previous-secret:}") String previousSecret,
      @Value("${alop.notification.callback.key-secrets:}") String keySecretsCsv) {
    return CallbackSecretResolver.fromCsv(activeSecret, previousSecret, keySecretsCsv);
  }

  @Bean
  CallbackReplayGuard notificationCallbackReplayGuard(
      @Value("${alop.notification.callback.replay-store:memory}") String replayStore,
      @Value("${alop.notification.callback.replay-key-prefix:alop:callback:nonce:notification:}") String keyPrefix,
      ObjectProvider<StringRedisTemplate> redisTemplateProvider) {
    if ("redis".equalsIgnoreCase(replayStore.trim())) {
      StringRedisTemplate redisTemplate = redisTemplateProvider.getIfAvailable();
      if (redisTemplate == null) {
        throw new IllegalStateException(
            "alop.notification.callback.replay-store=redis requires a configured StringRedisTemplate bean");
      }
      return new RedisCallbackReplayGuard(redisTemplate, keyPrefix);
    }
    return new InMemoryCallbackReplayGuard();
  }
}
