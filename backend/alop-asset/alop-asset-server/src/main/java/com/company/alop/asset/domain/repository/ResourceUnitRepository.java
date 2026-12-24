package com.company.alop.asset.domain.repository;

import com.company.alop.asset.domain.resourceunit.ResourceUnit;
import java.util.Optional;
import java.util.Set;

public interface ResourceUnitRepository {
  void save(ResourceUnit resourceUnit);

  Optional<ResourceUnit> findById(long tenantId, long resourceUnitId);

  Set<Long> findConflictScope(long tenantId, long resourceUnitId);
}
