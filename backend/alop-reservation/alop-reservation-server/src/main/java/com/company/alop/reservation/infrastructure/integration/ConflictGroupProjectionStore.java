package com.company.alop.reservation.infrastructure.integration;

import com.company.alop.reservation.domain.repository.ConflictGroupProjectionRepository;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe local read-only projection of {@code asset.conflict-group.*} events.
 * Used for pre-check conflict detection only; strict commit裁决 still calls {@code alop-asset}.
 */
public final class ConflictGroupProjectionStore implements ConflictGroupProjectionRepository {

  private final Map<Long, Map<Long, Set<Long>>> groupsByTenant = new ConcurrentHashMap<>();

  @Override
  public Set<Long> findPeerResourceIds(long tenantId, long resourceUnitId) {
    if (tenantId <= 0 || resourceUnitId <= 0) {
      throw new IllegalArgumentException("tenantId and resourceUnitId must be positive");
    }
    Map<Long, Set<Long>> tenantGroups = groupsByTenant.get(tenantId);
    if (tenantGroups == null || tenantGroups.isEmpty()) {
      return Set.of();
    }
    Set<Long> peers = new LinkedHashSet<>();
    for (Set<Long> members : tenantGroups.values()) {
      if (members.contains(resourceUnitId)) {
        for (Long member : members) {
          if (member != resourceUnitId) {
            peers.add(member);
          }
        }
      }
    }
    return Set.copyOf(peers);
  }

  @Override
  public void replaceGroupMembers(long tenantId, long groupId, Set<Long> memberResourceUnitIds) {
    if (tenantId <= 0 || groupId <= 0) {
      throw new IllegalArgumentException("tenantId and groupId must be positive");
    }
    Set<Long> sanitized = new LinkedHashSet<>();
    if (memberResourceUnitIds != null) {
      for (Long id : memberResourceUnitIds) {
        if (id != null && id > 0) {
          sanitized.add(id);
        }
      }
    }
    Map<Long, Set<Long>> tenantGroups = groupsByTenant.computeIfAbsent(
        tenantId, ignored -> new ConcurrentHashMap<>());
    if (sanitized.isEmpty()) {
      tenantGroups.remove(groupId);
    } else {
      tenantGroups.put(groupId, Set.copyOf(sanitized));
    }
  }

  @Override
  public void removeGroup(long tenantId, long groupId) {
    if (tenantId <= 0 || groupId <= 0) {
      throw new IllegalArgumentException("tenantId and groupId must be positive");
    }
    Map<Long, Set<Long>> tenantGroups = groupsByTenant.get(tenantId);
    if (tenantGroups != null) {
      tenantGroups.remove(groupId);
    }
  }
}
