package cc.ivera.alop.operations.domain.specification;

import cc.ivera.alop.operations.domain.workorder.OperationWorkOrder;

/** Selects work orders that are still operationally open. */
public class WorkOrderOpenSpecification implements Specification<OperationWorkOrder> {

  @Override
  public boolean isSatisfiedBy(OperationWorkOrder candidate) {
    return candidate != null && candidate.isOpen();
  }
}
