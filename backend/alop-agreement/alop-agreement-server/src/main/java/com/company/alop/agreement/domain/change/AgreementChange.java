package com.company.alop.agreement.domain.change;

import com.company.alop.agreement.api.enums.AgreementChangeType;
import com.company.alop.agreement.domain.model.AgreementErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.time.Instant;
import java.util.Objects;

/** Agreement change record; changes append new effective records rather than overwriting history. */
public class AgreementChange {

  public enum Status { DRAFT, SUBMITTED, PENDING_APPROVAL, APPROVED, EFFECTIVE, REJECTED, CANCELLED }

  private final long id;
  private final long tenantId;
  private final long agreementId;
  private final String changeNo;
  private final AgreementChangeType changeType;
  private final Instant effectiveDate;
  private final String reason;
  private final String beforeSnapshot;
  private final String afterSnapshot;
  private final String workflowInstanceId;
  private final Instant createdAt;
  private Status status;

  private AgreementChange(
      long id, long tenantId, long agreementId, String changeNo, AgreementChangeType changeType,
      Instant effectiveDate, String reason, String beforeSnapshot, String afterSnapshot,
      String workflowInstanceId, Status status, Instant createdAt) {
    this.id = id;
    this.tenantId = tenantId;
    this.agreementId = agreementId;
    this.changeNo = changeNo;
    this.changeType = changeType;
    this.effectiveDate = effectiveDate;
    this.reason = reason;
    this.beforeSnapshot = beforeSnapshot;
    this.afterSnapshot = afterSnapshot;
    this.workflowInstanceId = workflowInstanceId;
    this.status = status;
    this.createdAt = createdAt;
  }

  public static AgreementChange createDraft(
      long id, long tenantId, long agreementId, String changeNo, AgreementChangeType changeType,
      Instant effectiveDate, String reason, String beforeSnapshot, String afterSnapshot,
      String workflowInstanceId, Instant now) {
    if (id <= 0 || tenantId <= 0 || agreementId <= 0) {
      throw new IllegalArgumentException("Agreement change identifiers must be positive");
    }
    if (changeNo == null || changeNo.isBlank()) {
      throw new IllegalArgumentException("changeNo must not be blank");
    }
    Objects.requireNonNull(changeType, "changeType must not be null");
    Objects.requireNonNull(effectiveDate, "effectiveDate must not be null");
    if (beforeSnapshot == null || beforeSnapshot.isBlank() || afterSnapshot == null || afterSnapshot.isBlank()) {
      throw new IllegalArgumentException("beforeSnapshot and afterSnapshot are required");
    }
    Objects.requireNonNull(now, "now must not be null");
    return new AgreementChange(
        id, tenantId, agreementId, changeNo.trim(), changeType, effectiveDate, reason,
        beforeSnapshot, afterSnapshot, workflowInstanceId, Status.DRAFT, now);
  }

  public static AgreementChange rehydrate(
      long id, long tenantId, long agreementId, String changeNo, AgreementChangeType changeType,
      Instant effectiveDate, String reason, String beforeSnapshot, String afterSnapshot,
      String workflowInstanceId, Status status, Instant createdAt) {
    return new AgreementChange(
        id, tenantId, agreementId, changeNo, changeType, effectiveDate, reason, beforeSnapshot,
        afterSnapshot, workflowInstanceId, status, createdAt);
  }

  public void submit() {
    expect(Status.DRAFT, Status.SUBMITTED);
  }

  public void requestApproval() {
    expect(Status.SUBMITTED, Status.PENDING_APPROVAL);
  }

  public void approve() {
    expect(Status.PENDING_APPROVAL, Status.APPROVED);
  }

  public void reject() {
    expect(Status.PENDING_APPROVAL, Status.REJECTED);
  }

  public void markEffective() {
    expect(Status.APPROVED, Status.EFFECTIVE);
  }

  public void cancel() {
    if (status == Status.EFFECTIVE || status == Status.REJECTED || status == Status.CANCELLED) {
      throw new BusinessException(AgreementErrors.AGREEMENT_CHANGE_INVALID);
    }
    this.status = Status.CANCELLED;
  }

  private void expect(Status from, Status to) {
    if (status != from) {
      throw new BusinessException(AgreementErrors.AGREEMENT_CHANGE_INVALID);
    }
    this.status = to;
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public long agreementId() { return agreementId; }
  public String changeNo() { return changeNo; }
  public AgreementChangeType changeType() { return changeType; }
  public Instant effectiveDate() { return effectiveDate; }
  public String reason() { return reason; }
  public String beforeSnapshot() { return beforeSnapshot; }
  public String afterSnapshot() { return afterSnapshot; }
  public String workflowInstanceId() { return workflowInstanceId; }
  public Status status() { return status; }
  public Instant createdAt() { return createdAt; }
}
