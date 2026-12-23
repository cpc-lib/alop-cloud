package com.company.alop.agreement.domain.renewal;

import com.company.alop.agreement.domain.model.AgreementErrors;
import com.company.alop.agreement.domain.model.AgreementPeriod;
import com.company.alop.framework.common.error.BusinessException;
import java.time.Instant;
import java.util.Objects;

/** Renewal priority window granted to an expiring agreement before public re-letting. */
public class RenewalPriority {

  public enum Status { ACTIVE, DECIDED, EXPIRED, CANCELLED }

  private final long id;
  private final long tenantId;
  private final long agreementId;
  private final long customerId;
  private final long resourceUnitId;
  private final Instant priorityStart;
  private final Instant priorityEnd;
  private final String priorityMode;
  private Status status;
  private Instant decisionAt;
  private Long decisionBy;
  private String decisionReason;

  private RenewalPriority(
      long id, long tenantId, long agreementId, long customerId, long resourceUnitId,
      Instant priorityStart, Instant priorityEnd, String priorityMode, Status status,
      Instant decisionAt, Long decisionBy, String decisionReason) {
    this.id = id;
    this.tenantId = tenantId;
    this.agreementId = agreementId;
    this.customerId = customerId;
    this.resourceUnitId = resourceUnitId;
    this.priorityStart = priorityStart;
    this.priorityEnd = priorityEnd;
    this.priorityMode = priorityMode;
    this.status = status;
    this.decisionAt = decisionAt;
    this.decisionBy = decisionBy;
    this.decisionReason = decisionReason;
  }

  public static RenewalPriority create(
      long id, long tenantId, long agreementId, long customerId, long resourceUnitId,
      Instant priorityStart, Instant priorityEnd, String priorityMode) {
    if (id <= 0 || tenantId <= 0 || agreementId <= 0 || customerId <= 0 || resourceUnitId <= 0) {
      throw new IllegalArgumentException("Renewal priority identifiers must be positive");
    }
    new AgreementPeriod(priorityStart, priorityEnd);
    String mode = priorityMode == null || priorityMode.isBlank()
        ? "STANDARD" : priorityMode.trim().toUpperCase();
    return new RenewalPriority(
        id, tenantId, agreementId, customerId, resourceUnitId, priorityStart, priorityEnd,
        mode, Status.ACTIVE, null, null, null);
  }

  public static RenewalPriority rehydrate(
      long id, long tenantId, long agreementId, long customerId, long resourceUnitId,
      Instant priorityStart, Instant priorityEnd, String priorityMode, Status status,
      Instant decisionAt, Long decisionBy, String decisionReason) {
    return new RenewalPriority(
        id, tenantId, agreementId, customerId, resourceUnitId, priorityStart, priorityEnd,
        priorityMode, status, decisionAt, decisionBy, decisionReason);
  }

  public void decide(boolean approved, long decisionBy, String reason, Instant now) {
    if (status != Status.ACTIVE) {
      throw new BusinessException(AgreementErrors.AGREEMENT_RENEWAL_INVALID);
    }
    Objects.requireNonNull(now, "now must not be null");
    this.status = Status.DECIDED;
    this.decisionAt = now;
    this.decisionBy = decisionBy;
    this.decisionReason = approved
        ? (reason == null ? "APPROVED" : "APPROVED: " + reason)
        : (reason == null ? "REJECTED" : "REJECTED: " + reason);
  }

  public void expire(Instant now) {
    if (status != Status.ACTIVE) {
      throw new BusinessException(AgreementErrors.AGREEMENT_RENEWAL_INVALID);
    }
    if (now != null && now.isBefore(priorityEnd)) {
      throw new BusinessException(AgreementErrors.AGREEMENT_RENEWAL_INVALID);
    }
    this.status = Status.EXPIRED;
  }

  public void cancel() {
    if (status != Status.ACTIVE) {
      throw new BusinessException(AgreementErrors.AGREEMENT_RENEWAL_INVALID);
    }
    this.status = Status.CANCELLED;
  }

  public boolean activeAt(Instant instant) {
    return status == Status.ACTIVE && instant != null
        && !instant.isBefore(priorityStart) && instant.isBefore(priorityEnd);
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public long agreementId() { return agreementId; }
  public long customerId() { return customerId; }
  public long resourceUnitId() { return resourceUnitId; }
  public Instant priorityStart() { return priorityStart; }
  public Instant priorityEnd() { return priorityEnd; }
  public String priorityMode() { return priorityMode; }
  public Status status() { return status; }
  public Instant decisionAt() { return decisionAt; }
  public Long decisionBy() { return decisionBy; }
  public String decisionReason() { return decisionReason; }
}
