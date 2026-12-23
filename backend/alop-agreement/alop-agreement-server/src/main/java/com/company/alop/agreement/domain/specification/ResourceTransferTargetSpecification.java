package com.company.alop.agreement.domain.specification;

import com.company.alop.agreement.api.enums.AgreementStatus;
import com.company.alop.agreement.domain.agreement.Agreement;

/**
 * Resource transfer invariants: from != to; agreement signed/effective; target conflict-free and
 * tenant-safe (conflict/tenant checks are provided by the authoritative Asset/Reservation query).
 */
public final class ResourceTransferTargetSpecification
    implements DomainSpecification<ResourceTransferTargetSpecification.Candidate> {

  public record Candidate(
      Agreement agreement,
      long fromResourceUnitId,
      long toResourceUnitId,
      boolean targetTenantSafe,
      boolean targetConflictFree) {}

  @Override
  public boolean isSatisfiedBy(Candidate candidate) {
    if (candidate == null || candidate.agreement() == null) return false;
    if (candidate.fromResourceUnitId() <= 0 || candidate.toResourceUnitId() <= 0) return false;
    if (candidate.fromResourceUnitId() == candidate.toResourceUnitId()) return false;
    AgreementStatus status = candidate.agreement().status();
    boolean effective = status == AgreementStatus.SIGNED
        || status == AgreementStatus.EFFECTIVE
        || status == AgreementStatus.EXPIRING;
    return effective && candidate.targetTenantSafe() && candidate.targetConflictFree();
  }
}
