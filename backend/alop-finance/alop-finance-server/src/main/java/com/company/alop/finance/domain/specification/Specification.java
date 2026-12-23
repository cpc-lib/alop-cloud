package com.company.alop.finance.domain.specification;

import java.util.function.Predicate;

@FunctionalInterface
public interface Specification<T> {

  boolean isSatisfiedBy(T candidate);

  default Specification<T> and(Specification<T> other) {
    return candidate -> isSatisfiedBy(candidate) && other.isSatisfiedBy(candidate);
  }

  default Predicate<T> asPredicate() {
    return this::isSatisfiedBy;
  }
}
