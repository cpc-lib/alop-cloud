package com.company.alop.tenant.domain.migration;

import com.company.alop.tenant.domain.model.TenantId;
import java.time.Instant;
import java.util.Objects;

/** Domain state machine tracking a tenant route/schema migration task. */
public final class TenantMigrationTask {
    private final long taskId;
    private final TenantId tenantId;
    private final String sourceDatasourceKey;
    private final String targetDatasourceKey;
    private TenantMigrationStatus status;
    private String lastErrorCode;
    private long version;
    private Instant updatedAt;

    public TenantMigrationTask(long taskId, TenantId tenantId, String sourceDatasourceKey,
            String targetDatasourceKey, TenantMigrationStatus status, long version, Instant updatedAt) {
        if (taskId <= 0) {
            throw new IllegalArgumentException("taskId must be positive");
        }
        this.taskId = taskId;
        this.tenantId = Objects.requireNonNull(tenantId, "tenantId");
        if (sourceDatasourceKey == null || sourceDatasourceKey.isBlank()
                || targetDatasourceKey == null || targetDatasourceKey.isBlank()) {
            throw new IllegalArgumentException("source and target datasource keys are required");
        }
        if (sourceDatasourceKey.trim().equals(targetDatasourceKey.trim())) {
            throw new IllegalArgumentException("source and target datasource keys must differ");
        }
        this.sourceDatasourceKey = sourceDatasourceKey.trim();
        this.targetDatasourceKey = targetDatasourceKey.trim();
        this.status = Objects.requireNonNull(status, "status");
        if (version < 0) {
            throw new IllegalArgumentException("version must be non-negative");
        }
        this.version = version;
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
    }

    public void beginDrain(Instant now) { transition(TenantMigrationStatus.PLANNED, TenantMigrationStatus.DRAINING, now); }
    public void beginCopy(Instant now) { transition(TenantMigrationStatus.DRAINING, TenantMigrationStatus.COPYING, now); }
    public void beginVerify(Instant now) { transition(TenantMigrationStatus.COPYING, TenantMigrationStatus.VERIFYING, now); }
    public void markSwitched(Instant now) { transition(TenantMigrationStatus.VERIFYING, TenantMigrationStatus.SWITCHED, now); }
    public void complete(Instant now) { transition(TenantMigrationStatus.SWITCHED, TenantMigrationStatus.COMPLETED, now); }

    public void fail(String errorCode, Instant now) {
        if (status.isTerminal()) {
            throw new IllegalStateException("Cannot fail terminal migration task: " + status);
        }
        this.status = TenantMigrationStatus.FAILED;
        this.lastErrorCode = errorCode;
        this.updatedAt = Objects.requireNonNull(now, "now");
        this.version++;
    }

    public void rollback(Instant now) {
        if (status != TenantMigrationStatus.FAILED && status != TenantMigrationStatus.SWITCHED
                && status != TenantMigrationStatus.VERIFYING) {
            throw new IllegalStateException("Rollback not allowed from status: " + status);
        }
        this.status = TenantMigrationStatus.ROLLED_BACK;
        this.updatedAt = Objects.requireNonNull(now, "now");
        this.version++;
    }

    private void transition(TenantMigrationStatus expected, TenantMigrationStatus target, Instant now) {
        if (status != expected) {
            throw new IllegalStateException("Expected migration status " + expected + " but was " + status);
        }
        this.status = target;
        this.updatedAt = Objects.requireNonNull(now, "now");
        this.version++;
    }

    public long taskId() { return taskId; }
    public TenantId tenantId() { return tenantId; }
    public String sourceDatasourceKey() { return sourceDatasourceKey; }
    public String targetDatasourceKey() { return targetDatasourceKey; }
    public TenantMigrationStatus status() { return status; }
    public String lastErrorCode() { return lastErrorCode; }
    public long version() { return version; }
    public Instant updatedAt() { return updatedAt; }
}
