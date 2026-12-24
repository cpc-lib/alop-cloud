package com.company.alop.infra.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Persistence entity for append-only {@code audit_log}. */
public record AuditLogEntity(
        long id,
        long tenantId,
        long actorId,
        String category,
        String action,
        String resourceType,
        String resourceId,
        String beforeDigest,
        String afterDigest,
        String traceId,
        boolean immutable,
        LocalDateTime occurredAt) {
}
