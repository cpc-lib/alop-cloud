package com.company.alop.tenant.domain.migration;

/** States for zero-downtime tenant route or schema migrations. */
public enum TenantMigrationStatus {
    PLANNED,
    DRAINING,
    COPYING,
    VERIFYING,
    SWITCHED,
    COMPLETED,
    FAILED,
    ROLLED_BACK;

    public boolean isTerminal() {
        return this == COMPLETED || this == ROLLED_BACK;
    }
}
