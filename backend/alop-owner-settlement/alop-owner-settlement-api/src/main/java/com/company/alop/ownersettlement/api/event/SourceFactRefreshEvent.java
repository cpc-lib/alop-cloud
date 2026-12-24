package com.company.alop.ownersettlement.api.event;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Inbound notification that an upstream revenue, billing, invoice, or expense fact changed.
 * Used only to trigger eligibility refresh; authoritative data is re-fetched at calculate time.
 */
public record SourceFactRefreshEvent(
    String eventId,
    String eventType,
    long tenantId,
    String sourceType,
    String sourceId,
    Long ownerId,
    Long assetId,
    LocalDate businessDate,
    Instant occurredAt) {}
