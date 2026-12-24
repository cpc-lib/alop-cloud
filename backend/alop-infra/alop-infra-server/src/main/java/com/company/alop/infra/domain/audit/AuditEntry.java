package com.company.alop.infra.domain.audit;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.infra.api.enums.AuditCategory;
import com.company.alop.infra.domain.model.InfraErrors;
import java.time.Instant;
import java.util.Objects;

/**
 * Immutable domain record representing an audit trail entry.
 * Per {@code DOMAIN-SPEC.md}, {@link AuditCategory#FINANCE} and {@link AuditCategory#SECURITY}
 * entries are strictly immutable and cannot be modified or deleted.
 */
public record AuditEntry(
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

    public AuditEntry {
        if (tenantId <= 0) {
            throw new BusinessException(InfraErrors.INFRA_TENANT_MISMATCH);
        }
        Objects.requireNonNull(category, "category must not be null");
        action = requireNonBlank(action, "action");
        resourceType = requireNonBlank(resourceType, "resourceType");
        resourceId = requireNonBlank(resourceId, "resourceId");
        occurredAt = Objects.requireNonNull(occurredAt, "occurredAt must not be null");
        if (category.requiresImmutability()) {
            immutable = true;
        }
    }

    public static AuditEntry create(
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
        return new AuditEntry(
                id,
                tenantId,
                actorId,
                category,
                action,
                resourceType,
                resourceId,
                beforeDigest,
                afterDigest,
                traceId,
                category.requiresImmutability() || immutable,
                occurredAt);
    }

    /** Throws {@link InfraErrors#AUDIT_IMMUTABLE_VIOLATION} if this entry is immutable. */
    public void assertCanModify() {
        if (immutable || category.requiresImmutability()) {
            throw new BusinessException(InfraErrors.AUDIT_IMMUTABLE_VIOLATION);
        }
    }

    /** Throws {@link InfraErrors#AUDIT_IMMUTABLE_VIOLATION} if this entry is immutable. */
    public void assertCanDelete() {
        if (immutable || category.requiresImmutability()) {
            throw new BusinessException(InfraErrors.AUDIT_IMMUTABLE_VIOLATION);
        }
    }

    public void assertTenant(long expectedTenantId) {
        if (this.tenantId != expectedTenantId) {
            throw new BusinessException(InfraErrors.INFRA_TENANT_MISMATCH);
        }
    }

    private static String requireNonBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        return value.trim();
    }
}
