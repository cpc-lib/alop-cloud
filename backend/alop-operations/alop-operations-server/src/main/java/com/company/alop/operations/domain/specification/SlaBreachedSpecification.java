package com.company.alop.operations.domain.specification;

import com.company.alop.operations.domain.workorder.OperationWorkOrder;
import java.time.Instant;
import java.util.Objects;

/** Selects open work orders whose SLA deadline has passed. */
public class SlaBreachedSpecification implements Specification<OperationWorkOrder> {

  private final Instant now;

  public SlaBreachedSpecification(Instant now) {
    this.now = Objects.requireNonNull(now, "now must not be null");
  }

  @Override
  public boolean isSatisfiedBy(OperationWorkOrder candidate) {
    return candidate != null && candidate.isSlaBreached(now);
  }
}
