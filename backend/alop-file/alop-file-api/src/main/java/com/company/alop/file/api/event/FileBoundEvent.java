package com.company.alop.file.api.event;

import java.time.Instant;

/** Metadata-only event emitted when an available file is bound to a business entity. */
public record FileBoundEvent(
    String eventId,
    long tenantId,
    long fileId,
    long bindingId,
    String businessType,
    long businessId,
    String tag,
    long boundBy,
    Instant occurredAt) {}
