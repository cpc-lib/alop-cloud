package com.company.alop.reservation.domain.repository;

import java.util.Set;

/**
 * Read-only local projection of {@code asset.conflict-group.*} events owned by {@code alop-asset}.
 * Used for pre-checks; authoritative commit verification must still consult {@code alop-asset}.
 */
public interface ConflictGroupProjectionRepository {

  Set<Long> findPeerResourceIds(long tenantId, long resourceUnitId);

  void replaceGroupMembers(long tenantId, long groupId, Set<Long> memberResourceUnitIds);

  void removeGroup(long tenantId, long groupId);
}
