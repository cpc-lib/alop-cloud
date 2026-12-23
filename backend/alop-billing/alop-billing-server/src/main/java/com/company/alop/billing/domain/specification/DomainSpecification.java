package com.company.alop.billing.domain.specification;

@FunctionalInterface
public interface DomainSpecification<T> {
  boolean isSatisfiedBy(T candidate);

  default void check(T candidate, String code, String message) {
    if (!isSatisfiedBy(candidate)) {
      throw new com.company.alop.billing.domain.model.BillingDomainException(code, message);
    }
  }
}
