package com.company.alop.payment.infrastructure.config;

import com.company.alop.framework.redis.RedisCallbackReplayGuard;
import com.company.alop.framework.security.CallbackPublicKeyResolver;
import com.company.alop.framework.security.CallbackReplayGuard;
import com.company.alop.framework.security.CallbackSecretResolver;
import com.company.alop.framework.security.InMemoryCallbackReplayGuard;
import com.company.alop.payment.application.service.TenantMerchantCallbackKeyResolver;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Configures callback nonce replay guard, dual-secret {@code keyId} resolver, and per-tenant
 * direct-merchant {@code credentialRef} key resolver for {@code alop-payment}.
 * Set {@code alop.payment.callback.replay-store=redis} in multi-replica deployments.
 */
@Configuration(proxyBeanMethods = false)
public class PaymentCallbackConfiguration {

  @Bean
  TenantMerchantCallbackKeyResolver tenantMerchantCallbackKeyResolver(
      @Value("${alop.payment.callback.tenant-direct-keys:}") String tenantDirectKeysCsv) {
    Map<String, String> map = new LinkedHashMap<>();
    if (tenantDirectKeysCsv != null && !tenantDirectKeysCsv.isBlank()) {
      for (String entry : tenantDirectKeysCsv.split(",")) {
        int eq = entry.indexOf('=');
        if (eq > 0 && eq < entry.length() - 1) {
          map.put(entry.substring(0, eq).trim(), entry.substring(eq + 1).trim());
        }
      }
    }
    return TenantMerchantCallbackKeyResolver.fromMap(map);
  }

  @Bean
  CallbackSecretResolver paymentCallbackSecretResolver(
      @Value("${alop.payment.callback.secret:}") String activeSecret,
      @Value("${alop.payment.callback.previous-secret:}") String previousSecret,
      @Value("${alop.payment.callback.key-secrets:}") String keySecretsCsv) {
    return CallbackSecretResolver.fromCsv(activeSecret, previousSecret, keySecretsCsv);
  }

  @Bean
  CallbackPublicKeyResolver paymentCallbackPublicKeyResolver(
      @Value("${alop.payment.callback.rsa2.public-key:}") String activePublicKey,
      @Value("${alop.payment.callback.rsa2.previous-public-key:}") String previousPublicKey,
      @Value("${alop.payment.callback.rsa2.key-public-keys:}") String keyPublicKeysCsv) {
    return CallbackPublicKeyResolver.fromCsv(activePublicKey, previousPublicKey, keyPublicKeysCsv);
  }

  @Bean
  CallbackReplayGuard paymentCallbackReplayGuard(
      @Value("${alop.payment.callback.replay-store:memory}") String replayStore,
      @Value("${alop.payment.callback.replay-key-prefix:alop:callback:nonce:payment:}") String keyPrefix,
      ObjectProvider<StringRedisTemplate> redisTemplateProvider) {
    if ("redis".equalsIgnoreCase(replayStore.trim())) {
      StringRedisTemplate redisTemplate = redisTemplateProvider.getIfAvailable();
      if (redisTemplate == null) {
        throw new IllegalStateException(
            "alop.payment.callback.replay-store=redis requires a configured StringRedisTemplate bean");
      }
      return new RedisCallbackReplayGuard(redisTemplate, keyPrefix);
    }
    return new InMemoryCallbackReplayGuard();
  }
}
