package cc.ivera.alop.framework.redis;

import cc.ivera.alop.framework.idempotency.IdempotencyGuard;
import cc.ivera.alop.framework.lock.DistributedLockClient;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Auto-registers multi-replica Redis-backed {@link DistributedLockClient} (with monotonic
 * {@code fence_token} and optional Micrometer metrics) and {@link IdempotencyGuard} whenever a
 * {@link StringRedisTemplate} is present (disable via {@code alop.redis.concurrency.enabled=false}).
 */
@AutoConfiguration
@ConditionalOnBean(StringRedisTemplate.class)
@ConditionalOnProperty(prefix = "alop.redis.concurrency", name = "enabled", havingValue = "true", matchIfMissing = true)
public class AlopRedisConcurrencyAutoConfiguration {

  @Bean
  @ConditionalOnMissingBean(DistributedLockClient.class)
  public RedisDistributedLockClient redisDistributedLockClient(
      StringRedisTemplate redisTemplate,
      ObjectProvider<MeterRegistry> meterRegistryProvider,
      @Value("${alop.redis.lock.key-prefix:alop:lock:}") String keyPrefix) {
    return new RedisDistributedLockClient(
        redisTemplate, keyPrefix, Clock.systemUTC(), meterRegistryProvider.getIfAvailable());
  }

  @Bean
  @ConditionalOnMissingBean(IdempotencyGuard.class)
  public IdempotencyGuard redisIdempotencyGuard(
      StringRedisTemplate redisTemplate,
      @Value("${alop.redis.idempotency.key-prefix:alop:idempotency:}") String keyPrefix) {
    return new RedisIdempotencyGuard(redisTemplate, keyPrefix);
  }
}
