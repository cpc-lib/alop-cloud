package com.company.alop.search.domain.event;

import java.time.Instant;

/**
 * Pure domain event raised when a tenant reindex job transitions state.
 */
public record ReindexJobStateChangedDomainEvent(
    String jobId,
    long tenantId,
    String fromStatus,
    String toStatus,
    String targetNamespace,
    long processedCount,
    Instant occurredAt) {

  public ReindexJobStateChangedDomainEvent {
    if (jobId == null || jobId.isBlank() || tenantId <= 0 || occurredAt == null) {
      throw new IllegalArgumentException("Invalid ReindexJobStateChangedDomainEvent");
    }
  }
}
