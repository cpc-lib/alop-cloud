package com.company.alop.tenant.application.query;

import java.util.List;

/** Query matching SPEC {@code ListTenants}. */
public record ListTenantsQuery(List<Long> tenantIds) {
    public ListTenantsQuery {
        tenantIds = tenantIds == null ? List.of() : List.copyOf(tenantIds);
    }
}
