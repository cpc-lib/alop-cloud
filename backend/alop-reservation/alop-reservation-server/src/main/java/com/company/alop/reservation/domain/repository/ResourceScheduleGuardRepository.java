package com.company.alop.reservation.domain.repository;

import com.company.alop.reservation.domain.scheduleguard.ResourceScheduleGuard;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Domain repository interface for optimistic-CAS {@link ResourceScheduleGuard} records.
 * Implementations must load and claim guards in ascending {@code resourceUnitId} order
 * without using {@code SELECT ... FOR UPDATE}.
 */
public interface ResourceScheduleGuardRepository {

  Optional<ResourceScheduleGuard> find(long tenantId, long resourceUnitId);

  List<ResourceScheduleGuard> findAllSorted(long tenantId, Collection<Long> resourceUnitIds);

  boolean bumpVersionCas(long tenantId, long resourceUnitId, long expectedVersion);
}
