package com.company.alop.infra.domain.integrationtask;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.infra.api.enums.IntegrationTaskStatus;
import com.company.alop.infra.domain.model.InfraErrors;
import com.company.alop.infra.domain.policy.RetryBackoffPolicy;
import java.time.Instant;
import java.util.Objects;

/**
 * Aggregate root for {@code IntegrationTask} strictly enforcing the transitions in
 * {@code spec/alop-v7.0/02-domain/platform-integration/STATE-MACHINE.md}:
 * <ul>
 *   <li>{@code OPEN} --retry--&gt; {@code RETRYING}</li>
 *   <li>{@code RETRYING} --resolve--&gt; {@code RESOLVED}</li>
 *   <li>{@code RETRYING} --manualRequired--&gt; {@code WAITING_MANUAL}</li>
 *   <li>{@code WAITING_MANUAL} --retry--&gt; {@code RETRYING}</li>
 *   <li>{@code WAITING_MANUAL} --resolve--&gt; {@code RESOLVED}</li>
 *   <li>{@code OPEN} --cancelApproved--&gt; {@code CANCELLED}</li>
 *   <li>{@code WAITING_MANUAL} --cancelApproved--&gt; {@code CANCELLED}</li>
 * </ul>
 */
public final class IntegrationTask {

    private final long id;
    private final long tenantId;
    private final String taskType;
    private final String businessRef;
    private IntegrationTaskStatus status;
    private int retryCount;
    private final int maxRetries;
    private Instant nextRetryAt;
    private String lastErrorCode;
    private String lastErrorMessage;
    private Long ownerId;
    private String resolutionNote;
    private int version;
    private final Instant createdAt;
    private Instant updatedAt;

    public IntegrationTask(
            long id,
            long tenantId,
            String taskType,
            String businessRef,
            IntegrationTaskStatus status,
            int retryCount,
            int maxRetries,
            Instant nextRetryAt,
            String lastErrorCode,
            String lastErrorMessage,
            Long ownerId,
            String resolutionNote,
            int version,
            Instant createdAt,
            Instant updatedAt) {
        if (tenantId <= 0) {
            throw new BusinessException(InfraErrors.INFRA_TENANT_MISMATCH);
        }
        if (taskType == null || taskType.isBlank()) {
            throw new IllegalArgumentException("taskType must not be blank");
        }
        if (businessRef == null || businessRef.isBlank()) {
            throw new IllegalArgumentException("businessRef must not be blank");
        }
        if (maxRetries <= 0) {
            throw new IllegalArgumentException("maxRetries must be positive");
        }
        if (retryCount < 0) {
            throw new IllegalArgumentException("retryCount must not be negative");
        }
        this.id = id;
        this.tenantId = tenantId;
        this.taskType = taskType.trim();
        this.businessRef = businessRef.trim();
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.retryCount = retryCount;
        this.maxRetries = maxRetries;
        this.nextRetryAt = nextRetryAt;
        this.lastErrorCode = lastErrorCode;
        this.lastErrorMessage = lastErrorMessage;
        this.ownerId = ownerId;
        this.resolutionNote = resolutionNote;
        this.version = version;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
    }

    public static IntegrationTask open(
            long id,
            long tenantId,
            String taskType,
            String businessRef,
            int maxRetries,
            String lastErrorCode,
            String lastErrorMessage,
            Long ownerId,
            Instant now) {
        return new IntegrationTask(
                id,
                tenantId,
                taskType,
                businessRef,
                IntegrationTaskStatus.OPEN,
                0,
                maxRetries,
                now,
                lastErrorCode,
                lastErrorMessage,
                ownerId,
                null,
                0,
                now,
                now);
    }

    /** Transitions {@code OPEN} or {@code WAITING_MANUAL} -&gt; {@code RETRYING}. */
    public void retry(RetryBackoffPolicy backoffPolicy, Instant now) {
        Objects.requireNonNull(backoffPolicy, "backoffPolicy must not be null");
        Objects.requireNonNull(now, "now must not be null");
        if (this.status != IntegrationTaskStatus.OPEN && this.status != IntegrationTaskStatus.WAITING_MANUAL) {
            throw new BusinessException(InfraErrors.INTEGRATION_TASK_INVALID_TRANSITION);
        }
        if (this.status == IntegrationTaskStatus.OPEN && backoffPolicy.shouldEscalateToManual(this.retryCount, this.maxRetries)) {
            throw new BusinessException(InfraErrors.INTEGRATION_TASK_RETRY_EXHAUSTED);
        }
        this.retryCount++;
        this.status = IntegrationTaskStatus.RETRYING;
        this.nextRetryAt = backoffPolicy.nextRetryTime(now, this.retryCount);
        this.version++;
        this.updatedAt = now;
    }

    /** Transitions {@code RETRYING} -&gt; {@code WAITING_MANUAL}. */
    public void markManualRequired(String errorCode, String errorMessage, Instant now) {
        Objects.requireNonNull(now, "now must not be null");
        if (this.status != IntegrationTaskStatus.RETRYING) {
            throw new BusinessException(InfraErrors.INTEGRATION_TASK_INVALID_TRANSITION);
        }
        this.status = IntegrationTaskStatus.WAITING_MANUAL;
        this.lastErrorCode = errorCode;
        this.lastErrorMessage = errorMessage;
        this.nextRetryAt = null;
        this.version++;
        this.updatedAt = now;
    }

    /** Transitions {@code RETRYING} or {@code WAITING_MANUAL} -&gt; {@code RESOLVED}. */
    public void resolve(String resolutionNote, Instant now) {
        Objects.requireNonNull(now, "now must not be null");
        if (this.status != IntegrationTaskStatus.RETRYING && this.status != IntegrationTaskStatus.WAITING_MANUAL) {
            throw new BusinessException(InfraErrors.INTEGRATION_TASK_INVALID_TRANSITION);
        }
        this.status = IntegrationTaskStatus.RESOLVED;
        this.resolutionNote = resolutionNote;
        this.nextRetryAt = null;
        this.version++;
        this.updatedAt = now;
    }

    /** Transitions {@code OPEN} or {@code WAITING_MANUAL} -&gt; {@code CANCELLED}. */
    public void cancelApproved(String reason, Instant now) {
        Objects.requireNonNull(now, "now must not be null");
        if (this.status != IntegrationTaskStatus.OPEN && this.status != IntegrationTaskStatus.WAITING_MANUAL) {
            throw new BusinessException(InfraErrors.INTEGRATION_TASK_INVALID_TRANSITION);
        }
        this.status = IntegrationTaskStatus.CANCELLED;
        this.resolutionNote = reason;
        this.nextRetryAt = null;
        this.version++;
        this.updatedAt = now;
    }

    public void assignOwner(Long ownerId, Instant now) {
        this.ownerId = ownerId;
        this.version++;
        this.updatedAt = Objects.requireNonNull(now, "now must not be null");
    }

    public void assertTenant(long expectedTenantId) {
        if (this.tenantId != expectedTenantId) {
            throw new BusinessException(InfraErrors.INFRA_TENANT_MISMATCH);
        }
    }

    public long id() { return id; }
    public long tenantId() { return tenantId; }
    public String taskType() { return taskType; }
    public String businessRef() { return businessRef; }
    public IntegrationTaskStatus status() { return status; }
    public int retryCount() { return retryCount; }
    public int maxRetries() { return maxRetries; }
    public Instant nextRetryAt() { return nextRetryAt; }
    public String lastErrorCode() { return lastErrorCode; }
    public String lastErrorMessage() { return lastErrorMessage; }
    public Long ownerId() { return ownerId; }
    public String resolutionNote() { return resolutionNote; }
    public int version() { return version; }
    public Instant createdAt() { return createdAt; }
    public Instant updatedAt() { return updatedAt; }
}
