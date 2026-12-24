package com.company.alop.asset.application.query;

import java.util.Set;

public record ResourceAvailabilityView(
    long tenantId,
    long resourceUnitId,
    boolean available,
    String reason,
    Set<Long> checkedResourceIds) {
  public ResourceAvailabilityView {
    checkedResourceIds = checkedResourceIds == null ? Set.of() : Set.copyOf(checkedResourceIds);
  }
}
