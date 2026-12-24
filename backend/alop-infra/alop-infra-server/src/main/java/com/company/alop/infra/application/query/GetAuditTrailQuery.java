package com.company.alop.infra.application.query;

import com.company.alop.infra.api.enums.AuditCategory;

/** Query corresponding to {@code GetAuditTrail} in {@code DOMAIN-SPEC.md}. */
public record GetAuditTrailQuery(long tenantId, AuditCategory categoryFilter) {
}
