package com.company.alop.infra.application.command;

import com.company.alop.infra.api.enums.AuditCategory;

/** Command to append an audit log entry. */
public record RecordAuditEntryCommand(
        long tenantId,
        long actorId,
        AuditCategory category,
        String action,
        String resourceType,
        String resourceId,
        String beforeDigest,
        String afterDigest,
        String traceId,
        boolean immutable) {
}
