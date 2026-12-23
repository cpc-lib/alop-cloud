package com.company.alop.agreement.domain.service;

import com.company.alop.agreement.api.enums.AgreementType;
import com.company.alop.agreement.domain.agreement.Agreement;
import com.company.alop.agreement.domain.model.AgreementClosureFacts;
import com.company.alop.agreement.domain.model.AgreementErrors;
import com.company.alop.agreement.domain.policy.AgreementClosurePolicy;
import com.company.alop.agreement.domain.policy.AgreementExpiryPolicy;
import com.company.alop.agreement.domain.renewal.RenewalPriority;
import com.company.alop.agreement.domain.signature.SignatureProcess;
import com.company.alop.agreement.domain.specification.AgreementSignableSpecification;
import com.company.alop.agreement.domain.termination.AgreementTermination;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/** Stateless domain service coordinating agreement invariants across aggregates. */
public final class AgreementDomainService {

  private final AgreementSignableSpecification signableSpecification =
      new AgreementSignableSpecification();
  private final AgreementClosurePolicy closurePolicy = new AgreementClosurePolicy();
  private final AgreementExpiryPolicy expiryPolicy = new AgreementExpiryPolicy();

  public Agreement createDraft(
      long id, long tenantId, String agreementNo, AgreementType agreementType, long customerId,
      long sourceQuotationVersionId, long sourceReservationId, Long previousAgreementId,
      Instant startTime, Instant endTime, String currency, BigDecimal totalAmount,
      BigDecimal depositAmount, Instant now) {
    return Agreement.createDraft(
        id, tenantId, agreementNo, agreementType, customerId, sourceQuotationVersionId,
        sourceReservationId, previousAgreementId, startTime, endTime, currency, totalAmount,
        depositAmount, now);
  }

  /** Completes SIGNED transition once signature provider confirms the signature process. */
  public void sign(Agreement agreement, SignatureProcess signatureProcess, Instant now) {
    if (agreement == null || signatureProcess == null) {
      throw new BusinessException(AgreementErrors.AGREEMENT_INVALID_STATE);
    }
    if (!signableSpecification.isSatisfiedBy(agreement)) {
      if (agreement.status().isSignedOrLater()) {
        throw new BusinessException(AgreementErrors.AGREEMENT_ALREADY_SIGNED);
      }
      throw new BusinessException(AgreementErrors.AGREEMENT_INVALID_STATE);
    }
    if (signatureProcess.agreementId() != agreement.id()
        || signatureProcess.tenantId() != agreement.tenantId()
        || signatureProcess.status() != SignatureProcess.Status.SIGNED) {
      throw new BusinessException(AgreementErrors.AGREEMENT_SIGNATURE_INVALID);
    }
    agreement.sign(signatureProcess.updatedAt(), now);
  }

  public void requestTermination(Agreement agreement, AgreementTermination termination, Instant now) {
    Objects.requireNonNull(termination, "termination must not be null");
    termination.validateFor(agreement);
    agreement.requestTermination(now);
  }

  public void close(Agreement agreement, AgreementClosureFacts facts, Instant now) {
    closurePolicy.ensureClosable(agreement, facts);
    agreement.close(facts, now);
  }

  public RenewalPriority createRenewalPriority(
      long id, Agreement agreement, long resourceUnitId, Instant priorityStart,
      Instant priorityEnd, String priorityMode) {
    if (agreement == null) {
      throw new BusinessException(AgreementErrors.AGREEMENT_NOT_FOUND);
    }
    if (agreement.status() != com.company.alop.agreement.api.enums.AgreementStatus.EFFECTIVE
        && agreement.status() != com.company.alop.agreement.api.enums.AgreementStatus.EXPIRING) {
      throw new BusinessException(AgreementErrors.AGREEMENT_RENEWAL_INVALID);
    }
    Instant effectiveEnd = priorityEnd;
    if (effectiveEnd == null || effectiveEnd.isAfter(agreement.endTime())) {
      effectiveEnd = agreement.endTime();
    }
    return RenewalPriority.create(
        id, agreement.tenantId(), agreement.id(), agreement.customerId(), resourceUnitId,
        priorityStart, effectiveEnd, priorityMode);
  }

  public AgreementExpiryPolicy expiryPolicy() {
    return expiryPolicy;
  }
}
