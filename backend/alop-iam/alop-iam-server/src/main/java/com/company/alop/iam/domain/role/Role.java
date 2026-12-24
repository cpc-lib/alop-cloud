package com.company.alop.iam.domain.role;

import com.company.alop.iam.api.enums.DataScopeType;
import com.company.alop.iam.api.enums.RoleStatus;
import com.company.alop.iam.domain.model.IamDomainException;
import com.company.alop.iam.domain.model.IamErrorCodes;
import com.company.alop.iam.domain.model.RoleId;
import com.company.alop.iam.domain.model.TenantId;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/** Aggregate root for a tenant-scoped RBAC role. */
public final class Role {
  private final RoleId roleId;
  private final TenantId tenantId;
  private final String roleCode;
  private String roleName;
  private RoleStatus status;
  private final int riskLevel;
  private DataScopeType dataScopeType;
  private final Set<Long> permissionIds;
  private int version;

  public Role(
      RoleId roleId,
      TenantId tenantId,
      String roleCode,
      String roleName,
      RoleStatus status,
      int riskLevel,
      DataScopeType dataScopeType,
      Set<Long> permissionIds,
      int version) {
    this.roleId = Objects.requireNonNull(roleId, "roleId must not be null");
    this.tenantId = Objects.requireNonNull(tenantId, "tenantId must not be null");
    if (roleCode == null || roleCode.isBlank()) {
      throw new IamDomainException(IamErrorCodes.INVALID_IDENTIFIER, 400, "roleCode is required");
    }
    if (roleName == null || roleName.isBlank()) {
      throw new IamDomainException(IamErrorCodes.INVALID_IDENTIFIER, 400, "roleName is required");
    }
    this.roleCode = roleCode.trim();
    this.roleName = roleName.trim();
    this.status = Objects.requireNonNull(status, "status must not be null");
    this.riskLevel = Math.max(0, riskLevel);
    this.dataScopeType = dataScopeType == null ? DataScopeType.SELF_ONLY : dataScopeType;
    this.permissionIds = new LinkedHashSet<>(permissionIds == null ? Set.of() : permissionIds);
    this.version = Math.max(0, version);
  }

  public void assignPermission(long permissionId) {
    if (permissionId <= 0) {
      throw new IamDomainException(IamErrorCodes.INVALID_IDENTIFIER, 400, "permissionId must be positive");
    }
    if (permissionIds.add(permissionId)) {
      version++;
    }
  }

  public void revokePermission(long permissionId) {
    if (permissionIds.remove(permissionId)) {
      version++;
    }
  }

  public void rename(String newName) {
    if (newName == null || newName.isBlank()) {
      throw new IamDomainException(IamErrorCodes.INVALID_IDENTIFIER, 400, "roleName is required");
    }
    if (!roleName.equals(newName.trim())) {
      this.roleName = newName.trim();
      this.version++;
    }
  }

  public void updateDataScope(DataScopeType newScope) {
    Objects.requireNonNull(newScope, "dataScopeType must not be null");
    if (this.dataScopeType != newScope) {
      this.dataScopeType = newScope;
      this.version++;
    }
  }

  public void disable() {
    if (this.status != RoleStatus.DISABLED) {
      this.status = RoleStatus.DISABLED;
      this.version++;
    }
  }

  public void activate() {
    if (this.status != RoleStatus.ACTIVE) {
      this.status = RoleStatus.ACTIVE;
      this.version++;
    }
  }

  public boolean belongsTo(TenantId targetTenantId) {
    return tenantId.equals(targetTenantId);
  }

  public RoleId roleId() {
    return roleId;
  }

  public TenantId tenantId() {
    return tenantId;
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

  public int riskLevel() {
    return riskLevel;
  }

  public DataScopeType dataScopeType() {
    return dataScopeType;
  }

  public Set<Long> permissionIds() {
    return Collections.unmodifiableSet(permissionIds);
  }

  public int version() {
    return version;
  }
}
