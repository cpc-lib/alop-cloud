package com.company.alop.framework.redis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.security.CallbackReplayGuard.CallbackReplayStoreException;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

class RedisCallbackReplayGuardTest {

  @Test
  void acquiresNonceAtomicallyViaSetIfAbsentAndFailsClosedOnOutage() {
    Map<String, Duration> store = new HashMap<>();
    boolean[] fail = {false};
    boolean[] returnNull = {false};

    @SuppressWarnings("unchecked")
    ValueOperations<String, String> ops = (ValueOperations<String, String>) Proxy.newProxyInstance(
        RedisCallbackReplayGuardTest.class.getClassLoader(),
        new Class<?>[] {ValueOperations.class},
        (proxy, method, args) -> {
          if ("setIfAbsent".equals(method.getName()) && args != null && args.length == 3) {
            if (fail[0]) {
              throw new IllegalStateException("redis down");
            }
            if (returnNull[0]) {
              return null;
            }
            String k = (String) args[0];
            Duration ttl = (Duration) args[2];
            if (store.containsKey(k)) {
              return Boolean.FALSE;
            }
            store.put(k, ttl);
            return Boolean.TRUE;
          }
          return null;
        });

    StringRedisTemplate template = new StringRedisTemplate() {
      @Override
      public ValueOperations<String, String> opsForValue() {
        return ops;
      }
    };

    RedisCallbackReplayGuard guard = new RedisCallbackReplayGuard(template, "alop:callback:nonce:payment:");
    assertTrue(guard.tryAcquire("nonce-1", Duration.ofSeconds(300)));
    assertFalse(guard.tryAcquire("nonce-1", Duration.ofSeconds(300)));
    assertEquals(Duration.ofSeconds(300), store.get("alop:callback:nonce:payment:nonce-1"));

    fail[0] = true;
    assertThrows(CallbackReplayStoreException.class, () -> guard.tryAcquire("nonce-2", Duration.ofSeconds(300)));

    fail[0] = false;
    returnNull[0] = true;
    assertThrows(CallbackReplayStoreException.class, () -> guard.tryAcquire("nonce-3", Duration.ofSeconds(300)));
  }
}
