package cc.ivera.alop.agreement.domain.specification;

/** Pure domain predicate reusable by aggregates, services and tests. */
@FunctionalInterface
public interface DomainSpecification<T> {

  boolean isSatisfiedBy(T candidate);
}
