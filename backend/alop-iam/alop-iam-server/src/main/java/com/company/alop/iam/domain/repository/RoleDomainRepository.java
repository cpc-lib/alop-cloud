package com.company.alop.iam.domain.repository;

import com.company.alop.iam.domain.model.RoleId;
import com.company.alop.iam.domain.model.TenantId;
import com.company.alop.iam.domain.role.Role;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Pure domain repository port for tenant-scoped {@link Role} aggregates. */
public interface RoleDomainRepository {
  Optional<Role> findById(TenantId tenantId, RoleId roleId);

  List<Role> findAllByIds(TenantId tenantId, Collection<RoleId> roleIds);

  boolean save(Role role, int expectedVersion);
}
