package com.company.alop.crm.domain.specification;

import com.company.alop.crm.api.enums.CustomerStatus;
import com.company.alop.crm.domain.customer.Customer;
import java.util.Objects;

/** Selects blacklisted customers when override approval is present. */
public class BlacklistOverrideSpecification implements Specification<Customer> {

  private final boolean overrideApproved;

  public BlacklistOverrideSpecification(boolean overrideApproved) {
    this.overrideApproved = overrideApproved;
  }

  @Override
  public boolean isSatisfiedBy(Customer candidate) {
    Objects.requireNonNull(candidate, "candidate must not be null");
    return candidate.status != CustomerStatus.BLACKLISTED || overrideApproved;
  }
}
