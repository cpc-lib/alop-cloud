package com.company.alop.operations.domain.specification;

import java.util.Objects;

/** Pure domain specification predicate. */
@FunctionalInterface
public interface Specification<T> {

  boolean isSatisfiedBy(T candidate);

  default Specification<T> and(Specification<T> other) {
    Objects.requireNonNull(other, "other must not be null");
    return candidate -> isSatisfiedBy(candidate) && other.isSatisfiedBy(candidate);
  }

  default Specification<T> or(Specification<T> other) {
    Objects.requireNonNull(other, "other must not be null");
    return candidate -> isSatisfiedBy(candidate) || other.isSatisfiedBy(candidate);
  }
}
