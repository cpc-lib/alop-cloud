package com.company.alop.search.domain.event;

import java.time.Instant;

/**
 * Pure domain event raised when a search document projection is applied.
 */
public record SearchDocumentIndexedDomainEvent(
    String eventId,
    long tenantId,
    String docType,
    long docId,
    long sourceVersion,
    String status,
    Instant occurredAt) {

  public SearchDocumentIndexedDomainEvent {
    if (tenantId <= 0 || docId <= 0 || docType == null || docType.isBlank() || occurredAt == null) {
      throw new IllegalArgumentException("Invalid SearchDocumentIndexedDomainEvent");
    }
    if (sourceVersion < 0) {
      throw new IllegalArgumentException("sourceVersion must be non-negative");
    }
  }
}
