package cc.ivera.alop.billing.domain.specification;

@FunctionalInterface
public interface DomainSpecification<T> {
  boolean isSatisfiedBy(T candidate);

  default void check(T candidate, String code, String message) {
    if (!isSatisfiedBy(candidate)) {
      throw new cc.ivera.alop.billing.domain.model.BillingDomainException(code, message);
    }
  }
}
