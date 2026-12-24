package com.company.alop.search.api.event;

import java.time.Instant;

/**
 * Published integration event emitted after a tenant-namespaced index rebuild completes.
 */
public record SearchReindexCompletedEvent(
    String eventId,
    String jobId,
    long tenantId,
    String targetNamespace,
    long processedCount,
    long rejectedStaleCount,
    Instant occurredAt) {

  public SearchReindexCompletedEvent {
    if (eventId == null || eventId.isBlank()) {
      throw new IllegalArgumentException("eventId must not be blank");
    }
    if (jobId == null || jobId.isBlank()) {
      throw new IllegalArgumentException("jobId must not be blank");
    }
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    if (targetNamespace == null || targetNamespace.isBlank()) {
      throw new IllegalArgumentException("targetNamespace must not be blank");
    }
    if (processedCount < 0 || rejectedStaleCount < 0) {
      throw new IllegalArgumentException("counts must be non-negative");
    }
    if (occurredAt == null) {
      throw new IllegalArgumentException("occurredAt must not be null");
    }
  }
}
