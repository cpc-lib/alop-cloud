package com.company.alop.operations.domain.policy;

import com.company.alop.operations.domain.model.TimeWindow;
import com.company.alop.operations.domain.renovation.RenovationOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Detects renovation overlaps with future lease windows using half-open interval semantics. */
public final class RenovationConflictPolicy {

  private RenovationConflictPolicy() {}

  public static List<TimeWindow> findConflicts(
      RenovationOrder renovation, List<TimeWindow> futureLeaseWindows) {
    Objects.requireNonNull(renovation, "renovation must not be null");
    if (futureLeaseWindows == null || futureLeaseWindows.isEmpty()) {
      return List.of();
    }
    List<TimeWindow> conflicts = new ArrayList<>();
    TimeWindow renovationWindow = renovation.window();
    for (TimeWindow lease : futureLeaseWindows) {
      if (lease != null && renovationWindow.overlaps(lease)) {
        conflicts.add(lease);
      }
    }
    return List.copyOf(conflicts);
  }
}
