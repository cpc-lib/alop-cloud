package com.company.alop.agreement.domain.policy;

import com.company.alop.agreement.api.enums.AgreementStatus;
import com.company.alop.agreement.domain.agreement.Agreement;
import com.company.alop.agreement.domain.event.AgreementExpiringEvent;
import com.company.alop.agreement.domain.specification.ExpiringReminderSpecification;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.OptionalInt;

/** Computes idempotent agreement reminder triggers (D90..D1) owned by the Agreement context. */
public final class AgreementExpiryPolicy {

  private final ExpiringReminderSpecification specification = new ExpiringReminderSpecification();

  public Optional<AgreementExpiringEvent> reminderFor(Agreement agreement, Instant now) {
    if (agreement == null || now == null || !specification.agreementEligible(agreement)) {
      return Optional.empty();
    }
    long remaining = ChronoUnit.DAYS.between(now, agreement.endTime());
    if (remaining < 0) {
      return Optional.empty();
    }
    OptionalInt stage = specification.stageFor((int) remaining);
    if (stage.isEmpty()) {
      return Optional.empty();
    }
    int days = stage.getAsInt();
    if (days == 90 && agreement.status() == AgreementStatus.EFFECTIVE) {
      agreement.markExpiring(now);
    }
    agreement.updateExpiryStage("D" + days);
    return Optional.of(new AgreementExpiringEvent(
        agreement.tenantId(), agreement.id(), agreement.version(), agreement.customerId(),
        agreement.endTime(), specification.triggerKey(agreement.id(), days), days, now));
  }
}
