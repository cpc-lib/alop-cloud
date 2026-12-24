package com.company.alop.infra.domain.jobmeta;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.infra.api.enums.JobStatus;
import com.company.alop.infra.domain.model.InfraErrors;
import java.time.Instant;
import java.util.Objects;

/**
 * Domain aggregate capturing scheduled job metadata and execution state transitions.
 */
public final class JobMeta {

    private final long id;
    private final long tenantId;
    private final String jobName;
    private String cronExpression;
    private final String ownerService;
    private JobStatus status;
    private Instant lastRunAt;
    private String lastRunStatus;
    private Instant nextRunAt;
    private int version;
    private Instant updatedAt;

    public JobMeta(
            long id,
            long tenantId,
            String jobName,
            String cronExpression,
            String ownerService,
            JobStatus status,
            Instant lastRunAt,
            String lastRunStatus,
            Instant nextRunAt,
            int version,
            Instant updatedAt) {
        if (tenantId <= 0) {
            throw new BusinessException(InfraErrors.INFRA_TENANT_MISMATCH);
        }
        if (jobName == null || jobName.isBlank()) {
            throw new IllegalArgumentException("jobName must not be blank");
        }
        if (ownerService == null || ownerService.isBlank()) {
            throw new IllegalArgumentException("ownerService must not be blank");
        }
        this.id = id;
        this.tenantId = tenantId;
        this.jobName = jobName.trim();
        this.cronExpression = validateCron(cronExpression);
        this.ownerService = ownerService.trim();
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.lastRunAt = lastRunAt;
        this.lastRunStatus = lastRunStatus;
        this.nextRunAt = nextRunAt;
        this.version = version;
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
    }

    public static JobMeta register(
            long id, long tenantId, String jobName, String cronExpression, String ownerService, Instant nextRunAt, Instant now) {
        return new JobMeta(id, tenantId, jobName, cronExpression, ownerService, JobStatus.IDLE, null, null, nextRunAt, 0, now);
    }

    public void updateSchedule(String newCronExpression, Instant nextRunAt, Instant now) {
        this.cronExpression = validateCron(newCronExpression);
        this.nextRunAt = nextRunAt;
        this.version++;
        this.updatedAt = Objects.requireNonNull(now, "now must not be null");
    }

    public void markStarted(Instant now) {
        if (this.status == JobStatus.DISABLED || this.status == JobStatus.RUNNING) {
            throw new BusinessException(InfraErrors.JOB_META_INVALID_TRANSITION);
        }
        this.status = JobStatus.RUNNING;
        this.lastRunAt = Objects.requireNonNull(now, "now must not be null");
        this.version++;
        this.updatedAt = now;
    }

    public void markCompleted(boolean succeeded, Instant nextRunAt, Instant now) {
        if (this.status != JobStatus.RUNNING) {
            throw new BusinessException(InfraErrors.JOB_META_INVALID_TRANSITION);
        }
        this.status = succeeded ? JobStatus.SUCCEEDED : JobStatus.FAILED;
        this.lastRunStatus = succeeded ? "SUCCEEDED" : "FAILED";
        this.nextRunAt = nextRunAt;
        this.version++;
        this.updatedAt = Objects.requireNonNull(now, "now must not be null");
    }

    public void disable(Instant now) {
        if (this.status == JobStatus.RUNNING) {
            throw new BusinessException(InfraErrors.JOB_META_INVALID_TRANSITION);
        }
        this.status = JobStatus.DISABLED;
        this.version++;
        this.updatedAt = Objects.requireNonNull(now, "now must not be null");
    }

    public void enable(Instant nextRunAt, Instant now) {
        if (this.status != JobStatus.DISABLED) {
            throw new BusinessException(InfraErrors.JOB_META_INVALID_TRANSITION);
        }
        this.status = JobStatus.IDLE;
        this.nextRunAt = nextRunAt;
        this.version++;
        this.updatedAt = Objects.requireNonNull(now, "now must not be null");
    }

    public void assertTenant(long expectedTenantId) {
        if (this.tenantId != expectedTenantId) {
            throw new BusinessException(InfraErrors.INFRA_TENANT_MISMATCH);
        }
    }

    public static String validateCron(String cron) {
        if (cron == null || cron.isBlank()) {
            throw new BusinessException(InfraErrors.JOB_META_INVALID_CRON);
        }
        String normalized = cron.trim().replaceAll("\\s+", " ");
        String[] fields = normalized.split(" ");
        if (fields.length != 5 && fields.length != 6) {
            throw new BusinessException(InfraErrors.JOB_META_INVALID_CRON);
        }
        return normalized;
    }

    public long id() { return id; }
    public long tenantId() { return tenantId; }
    public String jobName() { return jobName; }
    public String cronExpression() { return cronExpression; }
    public String ownerService() { return ownerService; }
    public JobStatus status() { return status; }
    public Instant lastRunAt() { return lastRunAt; }
    public String lastRunStatus() { return lastRunStatus; }
    public Instant nextRunAt() { return nextRunAt; }
    public int version() { return version; }
    public Instant updatedAt() { return updatedAt; }
}
