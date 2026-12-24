package com.company.alop.search.api.event;

import java.time.Instant;

/**
 * Published integration event emitted when a search document projection is updated.
 */
public record SearchIndexUpdatedEvent(
    String eventId,
    long tenantId,
    String docType,
    long docId,
    long sourceVersion,
    String status,
    Instant occurredAt) {

  public SearchIndexUpdatedEvent {
    if (eventId == null || eventId.isBlank()) {
      throw new IllegalArgumentException("eventId must not be blank");
    }
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    if (docType == null || docType.isBlank()) {
      throw new IllegalArgumentException("docType must not be blank");
    }
    if (docId <= 0) {
      throw new IllegalArgumentException("docId must be positive");
    }
    if (sourceVersion < 0) {
      throw new IllegalArgumentException("sourceVersion must be non-negative");
    }
    if (occurredAt == null) {
      throw new IllegalArgumentException("occurredAt must not be null");
    }
  }
}
