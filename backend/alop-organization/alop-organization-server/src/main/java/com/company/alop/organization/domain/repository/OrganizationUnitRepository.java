package com.company.alop.organization.domain.repository;

import com.company.alop.organization.domain.organizationunit.OrganizationUnit;
import java.util.List;
import java.util.Optional;

/**
 * Domain repository port for {@link OrganizationUnit} aggregates.
 */
public interface OrganizationUnitRepository {

  void save(OrganizationUnit unit);

  Optional<OrganizationUnit> findById(long tenantId, long orgId);

  List<OrganizationUnit> listByTenant(long tenantId);

  List<Long> findSubtreeIds(long tenantId, long orgId);
}
