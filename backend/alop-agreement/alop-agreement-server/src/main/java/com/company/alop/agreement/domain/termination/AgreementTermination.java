package com.company.alop.agreement.domain.termination;

import com.company.alop.agreement.api.enums.AgreementStatus;
import com.company.alop.agreement.domain.agreement.Agreement;
import com.company.alop.agreement.domain.model.AgreementErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.time.Instant;
import java.util.Objects;

/** Validated termination request with effective date and reason. */
public record AgreementTermination(Instant effectiveDate, String reason) {

  public AgreementTermination {
    Objects.requireNonNull(effectiveDate, "effectiveDate must not be null");
    if (reason == null || reason.isBlank()) {
      throw new IllegalArgumentException("termination reason must not be blank");
    }
    reason = reason.trim();
  }

  public static AgreementTermination of(Instant effectiveDate, String reason) {
    return new AgreementTermination(effectiveDate, reason);
  }

  /** Termination is only allowed for EFFECTIVE/EXPIRING agreements and inside the contract period. */
  public void validateFor(Agreement agreement) {
    Objects.requireNonNull(agreement, "agreement must not be null");
    AgreementStatus status = agreement.status();
    if (status != AgreementStatus.EFFECTIVE && status != AgreementStatus.EXPIRING) {
      throw new BusinessException(AgreementErrors.AGREEMENT_INVALID_STATE);
    }
    if (effectiveDate.isBefore(agreement.startTime()) || effectiveDate.isAfter(agreement.endTime())) {
      throw new IllegalArgumentException("effectiveDate must fall within agreement period");
    }
  }
}
