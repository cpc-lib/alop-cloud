package com.company.alop.iam.domain.specification;

import java.util.Objects;

/** Composable domain specification predicate. */
@FunctionalInterface
public interface Specification<T> {
  boolean isSatisfiedBy(T candidate);

  default Specification<T> and(Specification<T> other) {
    Objects.requireNonNull(other, "other must not be null");
    return candidate -> this.isSatisfiedBy(candidate) && other.isSatisfiedBy(candidate);
  }

  default Specification<T> or(Specification<T> other) {
    Objects.requireNonNull(other, "other must not be null");
    return candidate -> this.isSatisfiedBy(candidate) || other.isSatisfiedBy(candidate);
  }

  default Specification<T> negate() {
    return candidate -> !this.isSatisfiedBy(candidate);
  }
}
