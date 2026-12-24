package com.company.alop.integration.domain.integrationtask;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.integration.api.enums.IntegrationTaskStatus;
import com.company.alop.integration.domain.model.IntegrationErrorCodes;
import java.time.Instant;
import java.util.Objects;

/**
 * IntegrationTask aggregate root enforcing {@code platform-integration/STATE-MACHINE.md}.
 * <p>Valid transitions:
 * <ul>
 *   <li>OPEN -> RETRYING (retry)</li>
 *   <li>RETRYING -> RESOLVED (resolve)</li>
 *   <li>RETRYING -> WAITING_MANUAL (manualRequired)</li>
 *   <li>WAITING_MANUAL -> RETRYING (retry)</li>
 *   <li>WAITING_MANUAL -> RESOLVED (resolve)</li>
 *   <li>OPEN | WAITING_MANUAL -> CANCELLED (cancelApproved)</li>
 * </ul>
 */
public final class IntegrationTask {

    private final long id;
    private final long tenantId;
    private final String taskType;
    private final String businessType;
    private final Long businessId;
    private final String eventId;
    private IntegrationTaskStatus status;
    private int retryCount;
    private String lastErrorCode;
    private String lastErrorMessage;
    private Long ownerUserId;
    private boolean manualRequired;
    private Instant updatedAt;

    public IntegrationTask(
            long id,
            long tenantId,
            String taskType,
            String businessType,
            Long businessId,
            String eventId,
            IntegrationTaskStatus status,
            int retryCount,
            String lastErrorCode,
            String lastErrorMessage,
            Long ownerUserId,
            boolean manualRequired,
            Instant updatedAt) {
        if (id <= 0 || tenantId <= 0) {
            throw new IllegalArgumentException("id and tenantId must be positive");
        }
        this.id = id;
        this.tenantId = tenantId;
        this.taskType = Objects.requireNonNull(taskType, "taskType");
        this.businessType = businessType;
        this.businessId = businessId;
        this.eventId = eventId;
        this.status = Objects.requireNonNull(status, "status");
        this.retryCount = Math.max(0, retryCount);
        this.lastErrorCode = lastErrorCode;
        this.lastErrorMessage = lastErrorMessage;
        this.ownerUserId = ownerUserId;
        this.manualRequired = manualRequired;
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
    }

    public static IntegrationTask open(
            long id, long tenantId, String taskType, String businessType, Long businessId, String eventId, Instant now) {
        return new IntegrationTask(
                id, tenantId, taskType, businessType, businessId, eventId,
                IntegrationTaskStatus.OPEN, 0, null, null, null, false, now);
    }

    public void retry(long operatorId, Instant now) {
        if (status != IntegrationTaskStatus.OPEN && status != IntegrationTaskStatus.WAITING_MANUAL) {
            throw new BusinessException(IntegrationErrorCodes.INVALID_TASK_STATE);
        }
        this.status = IntegrationTaskStatus.RETRYING;
        this.retryCount += 1;
        this.ownerUserId = operatorId;
        this.manualRequired = false;
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    public void markManualRequired(String errorCode, String errorMessage, Instant now) {
        if (status != IntegrationTaskStatus.RETRYING) {
            throw new BusinessException(IntegrationErrorCodes.INVALID_TASK_STATE);
        }
        this.status = IntegrationTaskStatus.WAITING_MANUAL;
        this.manualRequired = true;
        this.lastErrorCode = errorCode;
        this.lastErrorMessage = errorMessage;
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    public void resolve(long operatorId, Instant now) {
        if (status != IntegrationTaskStatus.RETRYING && status != IntegrationTaskStatus.WAITING_MANUAL) {
            throw new BusinessException(IntegrationErrorCodes.INVALID_TASK_STATE);
        }
        this.status = IntegrationTaskStatus.RESOLVED;
        this.manualRequired = false;
        this.ownerUserId = operatorId;
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    public void cancelApproved(long operatorId, Instant now) {
        if (status != IntegrationTaskStatus.OPEN && status != IntegrationTaskStatus.WAITING_MANUAL) {
            throw new BusinessException(IntegrationErrorCodes.INVALID_TASK_STATE);
        }
        this.status = IntegrationTaskStatus.CANCELLED;
        this.manualRequired = false;
        this.ownerUserId = operatorId;
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    public long id() { return id; }
    public long tenantId() { return tenantId; }
    public String taskType() { return taskType; }
    public String businessType() { return businessType; }
    public Long businessId() { return businessId; }
    public String eventId() { return eventId; }
    public IntegrationTaskStatus status() { return status; }
    public int retryCount() { return retryCount; }
    public String lastErrorCode() { return lastErrorCode; }
    public String lastErrorMessage() { return lastErrorMessage; }
    public Long ownerUserId() { return ownerUserId; }
    public boolean manualRequired() { return manualRequired; }
    public Instant updatedAt() { return updatedAt; }
}
