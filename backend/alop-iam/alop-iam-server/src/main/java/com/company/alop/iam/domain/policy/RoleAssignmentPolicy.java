package com.company.alop.iam.domain.policy;

import com.company.alop.iam.domain.membership.TenantMembership;
import com.company.alop.iam.domain.model.IamDomainException;
import com.company.alop.iam.domain.model.IamErrorCodes;
import com.company.alop.iam.domain.role.Role;
import java.util.Objects;

/** Enforces IAM invariants before assigning a role to a tenant membership. */
public final class RoleAssignmentPolicy {

  private RoleAssignmentPolicy() {
  }

  public static void validateAssignment(TenantMembership membership, Role role) {
    Objects.requireNonNull(membership, "membership must not be null");
    Objects.requireNonNull(role, "role must not be null");
    if (!membership.status().isActive()) {
      throw new IamDomainException(
          IamErrorCodes.MEMBERSHIP_NOT_ACTIVE,
          409,
          "Active tenant membership is required before role assignment");
    }
    if (!role.belongsTo(membership.tenantId())) {
      throw new IamDomainException(
          IamErrorCodes.ROLE_TENANT_MISMATCH,
          403,
          "Role does not belong to the membership's tenant");
    }
    if (!role.status().isActive()) {
      throw new IamDomainException(
          IamErrorCodes.ROLE_NOT_ACTIVE,
          409,
          "Disabled role cannot be assigned");
    }
  }
}
