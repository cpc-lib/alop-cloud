package com.company.alop.iam.infrastructure.persistence.converter;

import com.company.alop.iam.api.enums.DataScopeType;
import com.company.alop.iam.api.enums.RoleStatus;
import com.company.alop.iam.application.service.TenantRbacRepository;
import com.company.alop.iam.domain.model.RoleId;
import com.company.alop.iam.domain.model.TenantId;
import com.company.alop.iam.domain.role.Role;
import java.util.Objects;
import java.util.Set;

/** Converts between {@link TenantRbacRepository.RoleRecord} and domain {@link Role}. */
public final class RoleRecordConverter {

  private RoleRecordConverter() {
  }

  public static Role toDomain(
      TenantRbacRepository.RoleRecord record,
      DataScopeType dataScopeType,
      Set<Long> permissionIds,
      int version) {
    Objects.requireNonNull(record, "record must not be null");
    return new Role(
        RoleId.of(record.roleId()),
        TenantId.of(record.tenantId()),
        record.roleCode(),
        record.roleName(),
        RoleStatus.fromCode(record.status()),
        record.riskLevel(),
        dataScopeType,
        permissionIds,
        version);
  }

  public static TenantRbacRepository.RoleRecord toRecord(Role role) {
    Objects.requireNonNull(role, "role must not be null");
    return new TenantRbacRepository.RoleRecord(
        role.roleId().value(),
        role.tenantId().value(),
        role.roleCode(),
        role.roleName(),
        role.status().name(),
        role.riskLevel());
  }
}
