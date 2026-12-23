package com.company.alop.agreement.domain.specification;

import com.company.alop.agreement.api.enums.AgreementType;
import com.company.alop.agreement.api.enums.PartyRole;
import com.company.alop.agreement.domain.agreement.Agreement;
import com.company.alop.agreement.domain.party.AgreementParty;
import java.time.Instant;
import java.util.List;

/** Every LEASE agreement must have exactly one active LESSEE at the evaluation time. */
public final class PartyAssignmentSpecification
    implements DomainSpecification<PartyAssignmentSpecification.Candidate> {

  public record Candidate(Agreement agreement, List<AgreementParty> parties, Instant at) {}

  @Override
  public boolean isSatisfiedBy(Candidate candidate) {
    if (candidate == null || candidate.agreement() == null || candidate.parties() == null) {
      return false;
    }
    Agreement agreement = candidate.agreement();
    Instant at = candidate.at() == null ? Instant.now() : candidate.at();
    long activeLessees = candidate.parties().stream()
        .filter(p -> p.tenantId() == agreement.tenantId() && p.agreementId() == agreement.id())
        .filter(p -> p.partyRole() == PartyRole.LESSEE && p.activeAt(at))
        .count();
    if (agreement.agreementType() == AgreementType.LEASE) {
      return activeLessees == 1;
    }
    return activeLessees <= 1;
  }
}
