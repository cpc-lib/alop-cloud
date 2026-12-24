package com.company.alop.search.infrastructure.mq;

import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe {@code (tenantId, consumerGroup, eventId)} idempotency guard for
 * in-process projection consumers and tests (production DB-backed path uses
 * {@code JdbcInboxDeduplicator}).
 */
public final class InMemoryEventIdempotencyGuard {

  private final Set<String> processedKeys = ConcurrentHashMap.newKeySet();

  public boolean tryMarkProcessed(long tenantId, String consumerGroup, String eventId) {
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    Objects.requireNonNull(consumerGroup, "consumerGroup must not be null");
    Objects.requireNonNull(eventId, "eventId must not be null");
    if (consumerGroup.isBlank() || eventId.isBlank()) {
      throw new IllegalArgumentException("consumerGroup and eventId must not be blank");
    }
    return processedKeys.add(buildKey(tenantId, consumerGroup, eventId));
  }

  public boolean isProcessed(long tenantId, String consumerGroup, String eventId) {
    return processedKeys.contains(buildKey(tenantId, consumerGroup, eventId));
  }

  public int processedCount() {
    return processedKeys.size();
  }

  private static String buildKey(long tenantId, String consumerGroup, String eventId) {
    return tenantId + ":" + consumerGroup.trim() + ":" + eventId.trim();
  }
}
