package com.company.alop.organization.application.query;

import com.company.alop.organization.domain.policy.DataScopeType;
import java.time.Instant;

/**
 * Query matching V7.0 SPEC {@code GetDataScope}.
 */
public record GetDataScopeTargetsQuery(
    long tenantId,
    long membershipId,
    Long orgId,
    DataScopeType scopeType,
    Instant asOf) {
}
