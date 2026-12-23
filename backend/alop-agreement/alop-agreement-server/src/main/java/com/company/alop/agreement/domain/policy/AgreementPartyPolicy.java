package com.company.alop.agreement.domain.policy;

import com.company.alop.agreement.domain.agreement.Agreement;
import com.company.alop.agreement.domain.model.AgreementErrors;
import com.company.alop.agreement.domain.party.AgreementParty;
import com.company.alop.agreement.domain.specification.PartyAssignmentSpecification;
import com.company.alop.framework.common.error.BusinessException;
import java.time.Instant;
import java.util.List;

/** Enforces AGREEMENT-PARTY-SPEC invariants including signed snapshot immutability. */
public final class AgreementPartyPolicy {

  private final PartyAssignmentSpecification assignmentSpecification = new PartyAssignmentSpecification();

  public void ensureMutableBeforeSigning(Agreement agreement) {
    if (agreement == null) {
      throw new BusinessException(AgreementErrors.AGREEMENT_NOT_FOUND);
    }
    if (agreement.isTimelineSignedOrLater()) {
      // Signed/effective party changes require AgreementChange(PARTY_CHANGE), not direct edits.
      throw new BusinessException(AgreementErrors.AGREEMENT_PARTY_INVALID);
    }
  }

  public void validate(Agreement agreement, List<AgreementParty> parties, Instant at) {
    validateDraft(agreement, parties, at);
    if (!assignmentSpecification.isSatisfiedBy(
        new PartyAssignmentSpecification.Candidate(agreement, parties, at))) {
      throw new BusinessException(AgreementErrors.AGREEMENT_PARTY_INVALID);
    }
  }

  /**
   * Draft mutation invariant: parties stay tenant/agreement scoped and at most one active LESSEE
   * may exist. Completeness (exactly one LESSEE) is enforced by {@link #validate}.
   */
  public void validateDraft(Agreement agreement, List<AgreementParty> parties, Instant at) {
    if (agreement == null || parties == null) {
      throw new BusinessException(AgreementErrors.AGREEMENT_PARTY_INVALID);
    }
    for (AgreementParty party : parties) {
      if (party.tenantId() != agreement.tenantId() || party.agreementId() != agreement.id()) {
        // Cross-tenant customer/party injection must fail closed.
        throw new BusinessException(AgreementErrors.AGREEMENT_PARTY_INVALID);
      }
    }
    Instant moment = at == null ? Instant.now() : at;
    long activeLessees = parties.stream()
        .filter(p -> p.partyRole() == com.company.alop.agreement.api.enums.PartyRole.LESSEE)
        .filter(p -> p.activeAt(moment))
        .count();
    if (activeLessees > 1) {
      throw new BusinessException(AgreementErrors.AGREEMENT_PARTY_INVALID);
    }
  }

  public void validateSnapshotFields(AgreementParty party) {
    String email = party.emailMaskedSnapshot();
    if (email != null && email.contains("@")) {
      int at = email.indexOf('@');
      if (at <= 0 || !email.substring(0, at).contains("*")) {
        // Unmasked e-mail snapshots are rejected; stored values must be masked.
        throw new BusinessException(AgreementErrors.AGREEMENT_PARTY_INVALID);
      }
    }
    if (party.legalNameSnapshot() == null || party.legalNameSnapshot().isBlank()) {
      throw new BusinessException(AgreementErrors.AGREEMENT_PARTY_INVALID);
    }
  }
}
