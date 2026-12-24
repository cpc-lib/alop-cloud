package com.company.alop.iam.domain.specification;

import com.company.alop.iam.domain.membership.TenantMembership;

/** Matches memberships currently in {@code ACTIVE} status. */
public final class ActiveMembershipSpecification implements Specification<TenantMembership> {
  @Override
  public boolean isSatisfiedBy(TenantMembership candidate) {
    return candidate != null && candidate.status().isActive();
  }
}
