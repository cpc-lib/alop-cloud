package cc.ivera.alop.iam.domain.specification;

import cc.ivera.alop.iam.domain.model.TenantId;
import cc.ivera.alop.iam.domain.role.Role;
import java.util.Objects;

/** Matches active roles belonging to a specific tenant. */
public final class SameTenantRoleSpecification implements Specification<Role> {
  private final TenantId tenantId;

  public SameTenantRoleSpecification(TenantId tenantId) {
    this.tenantId = Objects.requireNonNull(tenantId, "tenantId must not be null");
  }

  @Override
  public boolean isSatisfiedBy(Role candidate) {
    return candidate != null && candidate.belongsTo(tenantId) && candidate.status().isActive();
  }
}
