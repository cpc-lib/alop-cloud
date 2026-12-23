package com.company.alop.reservation.domain.conflict;

import java.util.List;

public record ConflictScopeKey(long tenantId, List<Long> resourceUnitIds) {

  public ConflictScopeKey {
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    resourceUnitIds = resourceUnitIds == null ? List.of() : resourceUnitIds.stream()
        .filter(id -> id != null && id > 0)
        .distinct()
        .sorted()
        .toList();
    if (resourceUnitIds.isEmpty()) {
      throw new IllegalArgumentException("resourceUnitIds must not be empty");
    }
  }
}
