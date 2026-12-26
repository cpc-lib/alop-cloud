package cc.ivera.alop.infra.application.command;

import cc.ivera.alop.infra.api.enums.AuditCategory;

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
