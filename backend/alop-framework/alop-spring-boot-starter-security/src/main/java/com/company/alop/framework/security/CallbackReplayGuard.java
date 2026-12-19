package com.company.alop.framework.security;

import java.time.Duration;

/**
 * Atomic nonce replay guard for signed external webhooks.
 * Returns {@code true} only the first time a nonce is observed within {@code ttl},
 * {@code false} for duplicates, and throws {@link CallbackReplayStoreException}
 * if the backing store is unavailable (callers should fail closed with HTTP 503 so
 * providers retry rather than misclassifying a valid delivery as a replay).
 */
@FunctionalInterface
public interface CallbackReplayGuard {

  boolean tryAcquire(String key, Duration ttl);

  final class CallbackReplayStoreException extends RuntimeException {
    public CallbackReplayStoreException(String message, Throwable cause) {
      super(message, cause);
    }

    public CallbackReplayStoreException(String message) {
      super(message);
    }
  }
}
