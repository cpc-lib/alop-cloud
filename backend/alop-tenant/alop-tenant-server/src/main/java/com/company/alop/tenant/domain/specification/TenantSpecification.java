package com.company.alop.tenant.domain.specification;

import com.company.alop.tenant.domain.tenant.Tenant;
import java.util.Objects;

/** Composable domain specification predicate for {@link Tenant} aggregates. */
@FunctionalInterface
public interface TenantSpecification {
    boolean isSatisfiedBy(Tenant tenant);

    default TenantSpecification and(TenantSpecification other) {
        Objects.requireNonNull(other, "other");
        return tenant -> isSatisfiedBy(tenant) && other.isSatisfiedBy(tenant);
    }

    default TenantSpecification or(TenantSpecification other) {
        Objects.requireNonNull(other, "other");
        return tenant -> isSatisfiedBy(tenant) || other.isSatisfiedBy(tenant);
    }

    default TenantSpecification negate() {
        return tenant -> !isSatisfiedBy(tenant);
    }
}
