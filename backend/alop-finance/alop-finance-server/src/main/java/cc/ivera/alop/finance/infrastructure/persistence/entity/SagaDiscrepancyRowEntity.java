package cc.ivera.alop.finance.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Strongly typed row entity for Saga discrepancy reconciliation reports. */
public class SagaDiscrepancyRowEntity {

  private long sagaId;
  private long tenantId;
  private String sagaType;
  private String sagaKey;
  private String status;
  private int attemptCount;
  private String lastError;
  private LocalDateTime nextRetryAt;
  private String claimToken;
  private LocalDateTime leaseUntil;
  private LocalDateTime updatedAt;
  private String failedStepName;
  private String failedStepStatus;
  private String failedStepError;
  private String discrepancyKind;

  public long getSagaId() {
    return sagaId;
  }

  public void setSagaId(long sagaId) {
    this.sagaId = sagaId;
  }

  public long getTenantId() {
    return tenantId;
  }

  public void setTenantId(long tenantId) {
    this.tenantId = tenantId;
  }

  public String getSagaType() {
    return sagaType;
  }

  public void setSagaType(String sagaType) {
    this.sagaType = sagaType;
  }

  public String getSagaKey() {
    return sagaKey;
  }

  public void setSagaKey(String sagaKey) {
    this.sagaKey = sagaKey;
  }

  public String getStatus() {
    return status;
  }

  public void setStatus(String status) {
    this.status = status;
  }

  public int getAttemptCount() {
    return attemptCount;
  }

  public void setAttemptCount(int attemptCount) {
    this.attemptCount = attemptCount;
  }

  public String getLastError() {
    return lastError;
  }

  public void setLastError(String lastError) {
    this.lastError = lastError;
  }

  public LocalDateTime getNextRetryAt() {
    return nextRetryAt;
  }

  public void setNextRetryAt(LocalDateTime nextRetryAt) {
    this.nextRetryAt = nextRetryAt;
  }

  public String getClaimToken() {
    return claimToken;
  }

  public void setClaimToken(String claimToken) {
    this.claimToken = claimToken;
  }

  public LocalDateTime getLeaseUntil() {
    return leaseUntil;
  }

  public void setLeaseUntil(LocalDateTime leaseUntil) {
    this.leaseUntil = leaseUntil;
  }

  public LocalDateTime getUpdatedAt() {
    return updatedAt;
  }

  public void setUpdatedAt(LocalDateTime updatedAt) {
    this.updatedAt = updatedAt;
  }

  public String getFailedStepName() {
    return failedStepName;
  }

  public void setFailedStepName(String failedStepName) {
    this.failedStepName = failedStepName;
  }

  public String getFailedStepStatus() {
    return failedStepStatus;
  }

  public void setFailedStepStatus(String failedStepStatus) {
    this.failedStepStatus = failedStepStatus;
  }

  public String getFailedStepError() {
    return failedStepError;
  }

  public void setFailedStepError(String failedStepError) {
    this.failedStepError = failedStepError;
  }

  public String getDiscrepancyKind() {
    return discrepancyKind;
  }

  public void setDiscrepancyKind(String discrepancyKind) {
    this.discrepancyKind = discrepancyKind;
  }
}
