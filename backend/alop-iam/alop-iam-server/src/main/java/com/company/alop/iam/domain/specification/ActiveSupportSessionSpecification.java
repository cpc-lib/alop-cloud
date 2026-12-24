package com.company.alop.iam.domain.specification;

import com.company.alop.iam.domain.model.TenantId;
import com.company.alop.iam.domain.supportsession.SupportSession;
import java.time.Instant;
import java.util.Objects;

/** Matches active, unexpired support sessions covering the requested tenant and scope. */
public final class ActiveSupportSessionSpecification implements Specification<SupportSession> {
  private final TenantId targetTenantId;
  private final String requiredScope;
  private final Instant now;

  public ActiveSupportSessionSpecification(TenantId targetTenantId, String requiredScope, Instant now) {
    this.targetTenantId = Objects.requireNonNull(targetTenantId, "targetTenantId must not be null");
    this.requiredScope = requiredScope;
    this.now = Objects.requireNonNull(now, "now must not be null");
  }

  @Override
  public boolean isSatisfiedBy(SupportSession candidate) {
    return candidate != null
        && candidate.isActiveAt(now)
        && candidate.coversTenant(targetTenantId)
        && candidate.coversScope(requiredScope);
  }
}
