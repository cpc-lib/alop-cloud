package cc.ivera.alop.iam.domain.repository;

import cc.ivera.alop.iam.domain.membership.TenantMembership;
import cc.ivera.alop.iam.domain.model.MembershipId;
import cc.ivera.alop.iam.domain.model.TenantId;
import java.util.Optional;

/** Pure domain repository port for {@link TenantMembership} aggregates. */
public interface TenantMembershipRepository {
  Optional<TenantMembership> findById(TenantId tenantId, MembershipId membershipId);

  boolean save(TenantMembership membership, int expectedVersion);
}
