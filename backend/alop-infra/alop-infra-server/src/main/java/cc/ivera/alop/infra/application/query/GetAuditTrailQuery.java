package cc.ivera.alop.infra.application.query;

import cc.ivera.alop.infra.api.enums.AuditCategory;

/** Query corresponding to {@code GetAuditTrail} in {@code DOMAIN-SPEC.md}. */
public record GetAuditTrailQuery(long tenantId, AuditCategory categoryFilter) {
}
