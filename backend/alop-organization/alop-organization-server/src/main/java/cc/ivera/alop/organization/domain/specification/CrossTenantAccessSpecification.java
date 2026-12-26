package cc.ivera.alop.organization.domain.specification;

import cc.ivera.alop.organization.domain.model.OrganizationDomainException;
import cc.ivera.alop.organization.domain.model.OrganizationErrorCode;

/**
 * Specification enforcing strict tenant isolation invariants.
 */
public final class CrossTenantAccessSpecification {

  private CrossTenantAccessSpecification() {
  }

  public static boolean isSameTenant(long expectedTenantId, long actualTenantId) {
    return expectedTenantId > 0 && expectedTenantId == actualTenantId;
  }

  public static void requireSameTenant(long expectedTenantId, long actualTenantId, OrganizationErrorCode errorCode) {
    if (!isSameTenant(expectedTenantId, actualTenantId)) {
      throw new OrganizationDomainException(errorCode);
    }
  }
}
