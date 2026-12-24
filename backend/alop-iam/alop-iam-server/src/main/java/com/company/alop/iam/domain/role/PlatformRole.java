package com.company.alop.iam.domain.role;

import com.company.alop.iam.api.enums.RoleStatus;
import com.company.alop.iam.domain.model.IamDomainException;
import com.company.alop.iam.domain.model.IamErrorCodes;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Aggregate root for a platform-scoped role.
 *
 * <p>Per SPEC invariant: platform scope never uses {@code tenant_id = 0} as an identity substitute.
 */
public final class PlatformRole {
  private final long platformRoleId;
  private final String roleCode;
  private final String roleName;
  private final RoleStatus status;
  private final Set<String> permissionCodes;

  public PlatformRole(
      long platformRoleId,
      String roleCode,
      String roleName,
      RoleStatus status,
      Set<String> permissionCodes) {
    if (platformRoleId <= 0) {
      throw new IamDomainException(IamErrorCodes.INVALID_IDENTIFIER, 400, "platformRoleId must be positive");
    }
    if (roleCode == null || roleCode.isBlank()) {
      throw new IamDomainException(IamErrorCodes.INVALID_IDENTIFIER, 400, "roleCode is required");
    }
    this.platformRoleId = platformRoleId;
    this.roleCode = roleCode.trim();
    this.roleName = roleName == null || roleName.isBlank() ? this.roleCode : roleName.trim();
    this.status = Objects.requireNonNull(status, "status must not be null");
    this.permissionCodes = new LinkedHashSet<>(permissionCodes == null ? Set.of() : permissionCodes);
  }

  public boolean grants(String permissionCode) {
    return status.isActive() && permissionCode != null && permissionCodes.contains(permissionCode);
  }

  public long platformRoleId() {
    return platformRoleId;
  }

  public String roleCode() {
    return roleCode;
  }

  public String roleName() {
    return roleName;
  }

  public RoleStatus status() {
    return status;
  }

  public Set<String> permissionCodes() {
    return Collections.unmodifiableSet(permissionCodes);
  }
}
