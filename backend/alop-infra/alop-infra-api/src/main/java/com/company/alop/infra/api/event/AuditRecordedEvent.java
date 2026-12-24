package com.company.alop.infra.api.event;

import com.company.alop.infra.api.enums.AuditCategory;
import java.time.Instant;

/** Emitted when an audit entry is appended. */
public record AuditRecordedEvent(
        String eventId,
        long tenantId,
        long auditId,
        AuditCategory category,
        String action,
        String resourceType,
        String resourceId,
        Instant occurredAt) {
}
