package com.company.alop.infra.api.enums;

/** Audit log classification. {@link #FINANCE} and {@link #SECURITY} are strictly immutable. */
public enum AuditCategory {
    FINANCE,
    SECURITY,
    CONFIG,
    INTEGRATION,
    OPERATIONS,
    SYSTEM;

    public boolean requiresImmutability() {
        return this == FINANCE || this == SECURITY;
    }
}
