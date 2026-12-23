package com.company.alop.finance.domain.specification;

import com.company.alop.finance.api.enums.ReceivableStatus;
import com.company.alop.finance.domain.receivable.Receivable;
import java.time.LocalDate;

public record ReceivableOverdueSpecification(LocalDate asOfDate) implements Specification<Receivable> {

  @Override
  public boolean isSatisfiedBy(Receivable r) {
    if (r == null || asOfDate == null) {
      return false;
    }
    boolean open = r.status == ReceivableStatus.OPEN || r.status == ReceivableStatus.PARTIALLY_SETTLED;
    return open && r.outstandingAmount.signum() > 0 && r.dueDate.isBefore(asOfDate);
  }
}
