package com.company.alop.agreement.domain.agreement;

import com.company.alop.agreement.api.enums.AgreementStatus;
import com.company.alop.agreement.api.enums.AgreementType;
import com.company.alop.agreement.domain.model.AgreementClosureFacts;
import com.company.alop.agreement.domain.model.AgreementErrors;
import com.company.alop.agreement.domain.model.AgreementPeriod;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Agreement aggregate root. State can only be changed through explicit commands; optimistic
 * version increments on every transition. No persistence framework dependencies.
 */
public class Agreement {

  private final long id;
  private final long tenantId;
  private final String agreementNo;
  private final AgreementType agreementType;
  private final long customerId;
  private final long sourceQuotationVersionId;
  private final long sourceReservationId;
  private final Long previousAgreementId;
  private final Instant startTime;
  private final Instant endTime;
  private final String currency;
  private final BigDecimal totalAmount;
  private final BigDecimal depositAmount;
  private final Instant createdAt;
  private Instant signTime;
  private AgreementStatus status;
  private String expiryStage;
  private String workflowInstanceId;
  private int version;
  private Instant updatedAt;

  private Agreement(
      long id, long tenantId, String agreementNo, AgreementType agreementType, long customerId,
      long sourceQuotationVersionId, long sourceReservationId, Long previousAgreementId,
      Instant signTime, Instant startTime, Instant endTime, String currency,
      BigDecimal totalAmount, BigDecimal depositAmount, AgreementStatus status,
      String expiryStage, String workflowInstanceId, int version, Instant createdAt, Instant updatedAt) {
    this.id = id;
    this.tenantId = tenantId;
    this.agreementNo = agreementNo;
    this.agreementType = agreementType;
    this.customerId = customerId;
    this.sourceQuotationVersionId = sourceQuotationVersionId;
    this.sourceReservationId = sourceReservationId;
    this.previousAgreementId = previousAgreementId;
    this.signTime = signTime;
    this.startTime = startTime;
    this.endTime = endTime;
    this.currency = currency;
    this.totalAmount = totalAmount;
    this.depositAmount = depositAmount;
    this.status = Objects.requireNonNull(status, "status must not be null");
    this.expiryStage = expiryStage == null ? "NONE" : expiryStage;
    this.workflowInstanceId = workflowInstanceId;
    this.version = version;
    this.createdAt = createdAt;
    this.updatedAt = updatedAt;
  }

  public static Agreement createDraft(
      long id, long tenantId, String agreementNo, AgreementType agreementType, long customerId,
      long sourceQuotationVersionId, long sourceReservationId, Long previousAgreementId,
      Instant startTime, Instant endTime, String currency, BigDecimal totalAmount,
      BigDecimal depositAmount, Instant now) {
    requireText(agreementNo, "agreementNo");
    Objects.requireNonNull(agreementType, "agreementType must not be null");
    requirePositive(tenantId, "tenantId");
    requirePositive(customerId, "customerId");
    requirePositive(sourceQuotationVersionId, "sourceQuotationVersionId");
    requirePositive(sourceReservationId, "sourceReservationId");
    new AgreementPeriod(startTime, endTime);
    if (currency == null || currency.length() != 3) {
      throw new IllegalArgumentException("currency must be a 3-letter code");
    }
    if (totalAmount == null || totalAmount.signum() < 0) {
      throw new IllegalArgumentException("totalAmount must not be negative");
    }
    BigDecimal deposit = depositAmount == null ? BigDecimal.ZERO : depositAmount;
    if (deposit.signum() < 0) {
      throw new IllegalArgumentException("depositAmount must not be negative");
    }
    Instant ts = Objects.requireNonNull(now, "now must not be null");
    return new Agreement(
        id, tenantId, agreementNo.trim(), agreementType, customerId, sourceQuotationVersionId,
        sourceReservationId, previousAgreementId, null, startTime, endTime,
        currency.toUpperCase(), totalAmount.setScale(2, java.math.RoundingMode.HALF_UP),
        deposit.setScale(2, java.math.RoundingMode.HALF_UP), AgreementStatus.DRAFT, "NONE",
        null, 0, ts, ts);
  }

  public static Agreement rehydrate(
      long id, long tenantId, String agreementNo, AgreementType agreementType, long customerId,
      long sourceQuotationVersionId, long sourceReservationId, Long previousAgreementId,
      Instant signTime, Instant startTime, Instant endTime, String currency,
      BigDecimal totalAmount, BigDecimal depositAmount, AgreementStatus status,
      String expiryStage, String workflowInstanceId, int version, Instant createdAt, Instant updatedAt) {
    return new Agreement(
        id, tenantId, agreementNo, agreementType, customerId, sourceQuotationVersionId,
        sourceReservationId, previousAgreementId, signTime, startTime, endTime, currency,
        totalAmount, depositAmount, status, expiryStage, workflowInstanceId, version,
        createdAt, updatedAt);
  }

  public void submit(Instant now) {
    transition(AgreementStatus.PENDING_APPROVAL, now);
  }

  public void approve(Instant now) {
    transition(AgreementStatus.APPROVED, now);
  }

  public void reject(Instant now) {
    transition(AgreementStatus.DRAFT, now);
  }

  public void startSignature(Instant now) {
    transition(AgreementStatus.WAITING_SIGNATURE, now);
  }

  public void sign(Instant signedAt, Instant now) {
    if (status.isSignedOrLater()) {
      throw new BusinessException(AgreementErrors.AGREEMENT_ALREADY_SIGNED);
    }
    Instant ts = Objects.requireNonNull(now, "now must not be null");
    transition(AgreementStatus.SIGNED, ts);
    this.signTime = signedAt == null ? ts : signedAt;
  }

  public void activate(Instant now) {
    transition(AgreementStatus.EFFECTIVE, now);
  }

  public void markExpiring(Instant now) {
    transition(AgreementStatus.EXPIRING, now);
  }

  public void expire(Instant now) {
    transition(AgreementStatus.EXPIRED, now);
  }

  public void requestTermination(Instant now) {
    transition(AgreementStatus.TERMINATING, now);
  }

  public void terminate(Instant now) {
    transition(AgreementStatus.TERMINATED, now);
  }

  public void close(AgreementClosureFacts facts, Instant now) {
    if ((status != AgreementStatus.EXPIRED && status != AgreementStatus.TERMINATED)
        || facts == null || !facts.closable()) {
      throw new BusinessException(AgreementErrors.AGREEMENT_NOT_CLOSABLE);
    }
    transition(AgreementStatus.CLOSED, now);
  }

  /** Updates reminder stage without mutating lifecycle status (idempotent per trigger key). */
  public void updateExpiryStage(String stage) {
    this.expiryStage = (stage == null || stage.isBlank()) ? "NONE" : stage.trim().toUpperCase();
  }

  public void bindWorkflow(String workflowInstanceId) {
    this.workflowInstanceId = workflowInstanceId;
  }

  public boolean isTimelineSignedOrLater() {
    return status.isSignedOrLater();
  }

  public boolean periodContains(Instant instant) {
    return new AgreementPeriod(startTime, endTime).contains(instant);
  }

  private void transition(AgreementStatus target, Instant now) {
    if (!AgreementStateMachine.canTransition(status, target)) {
      throw new BusinessException(AgreementErrors.AGREEMENT_INVALID_STATE);
    }
    this.status = target;
    this.version++;
    this.updatedAt = Objects.requireNonNull(now, "now must not be null");
  }

  private static void requireText(String value, String field) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException(field + " must not be blank");
    }
  }

  private static void requirePositive(long value, String field) {
    if (value <= 0) {
      throw new IllegalArgumentException(field + " must be positive");
    }
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public String agreementNo() { return agreementNo; }
  public AgreementType agreementType() { return agreementType; }
  public long customerId() { return customerId; }
  public long sourceQuotationVersionId() { return sourceQuotationVersionId; }
  public long sourceReservationId() { return sourceReservationId; }
  public Long previousAgreementId() { return previousAgreementId; }
  public Instant signTime() { return signTime; }
  public Instant startTime() { return startTime; }
  public Instant endTime() { return endTime; }
  public String currency() { return currency; }
  public BigDecimal totalAmount() { return totalAmount; }
  public BigDecimal depositAmount() { return depositAmount; }
  public AgreementStatus status() { return status; }
  public String expiryStage() { return expiryStage; }
  public String workflowInstanceId() { return workflowInstanceId; }
  public int version() { return version; }
  public Instant createdAt() { return createdAt; }
  public Instant updatedAt() { return updatedAt; }
}
