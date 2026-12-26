package cc.ivera.alop.organization.application.query;

import cc.ivera.alop.organization.domain.policy.DataScopeType;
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
