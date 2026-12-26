package cc.ivera.alop.billing.domain.specification;

import cc.ivera.alop.billing.domain.bill.Bill;

public final class BillIssuableSpecification implements DomainSpecification<Bill> {
  @Override
  public boolean isSatisfiedBy(Bill bill) {
    return bill != null && !bill.items().isEmpty() && bill.payableAmount().signum() >= 0;
  }
}
