package com.company.alop.infra.api.dto;

import com.company.alop.infra.api.enums.AuditCategory;
import java.time.Instant;

/** Read model for an append-only audit log entry. */
public record AuditLogDto(
        long id,
        long tenantId,
        long actorId,
        AuditCategory category,
        String action,
        String resourceType,
        String resourceId,
        String beforeDigest,
        String afterDigest,
        String traceId,
        boolean immutable,
        Instant occurredAt) {
}
