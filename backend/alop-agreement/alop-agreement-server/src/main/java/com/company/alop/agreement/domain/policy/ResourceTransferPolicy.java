package com.company.alop.agreement.domain.policy;

import com.company.alop.agreement.api.enums.AgreementStatus;
import com.company.alop.agreement.domain.agreement.Agreement;
import com.company.alop.agreement.domain.model.AgreementErrors;
import com.company.alop.agreement.domain.resourcetransfer.ResourceTransfer;
import com.company.alop.agreement.domain.specification.ResourceTransferTargetSpecification;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.math.RoundingMode;

/** Validates resource-transfer eligibility, target safety and quote arithmetic. */
public final class ResourceTransferPolicy {

  private final ResourceTransferTargetSpecification targetSpecification =
      new ResourceTransferTargetSpecification();

  public void ensureAgreementEligible(Agreement agreement, long fromResourceUnitId,
      long toResourceUnitId, boolean targetTenantSafe, boolean targetConflictFree) {
    if (agreement == null) {
      throw new BusinessException(AgreementErrors.AGREEMENT_NOT_FOUND);
    }
    AgreementStatus status = agreement.status();
    if (status != AgreementStatus.SIGNED && status != AgreementStatus.EFFECTIVE
        && status != AgreementStatus.EXPIRING) {
      throw new BusinessException(AgreementErrors.RESOURCE_TRANSFER_INVALID_STATE);
    }
    if (fromResourceUnitId == toResourceUnitId) {
      throw new BusinessException(AgreementErrors.RESOURCE_TRANSFER_SAME_RESOURCE);
    }
    if (!targetSpecification.isSatisfiedBy(new ResourceTransferTargetSpecification.Candidate(
        agreement, fromResourceUnitId, toResourceUnitId, targetTenantSafe, targetConflictFree))) {
      throw new BusinessException(AgreementErrors.RESOURCE_TRANSFER_TARGET_CONFLICT);
    }
  }

  public void validateQuote(ResourceTransfer transfer, BigDecimal priceDifference,
      BigDecimal depositDifference) {
    if (transfer == null) {
      throw new BusinessException(AgreementErrors.RESOURCE_TRANSFER_INVALID_STATE);
    }
    if (priceDifference != null && priceDifference.stripTrailingZeros().scale() > 2) {
      throw new IllegalArgumentException("priceDifference supports at most 2 decimals");
    }
    if (depositDifference != null && depositDifference.stripTrailingZeros().scale() > 2) {
      throw new IllegalArgumentException("depositDifference supports at most 2 decimals");
    }
  }

  public BigDecimal netImpact(BigDecimal priceDifference, BigDecimal depositDifference) {
    BigDecimal price = priceDifference == null ? BigDecimal.ZERO : priceDifference;
    BigDecimal deposit = depositDifference == null ? BigDecimal.ZERO : depositDifference;
    return price.add(deposit).setScale(2, RoundingMode.HALF_UP);
  }
}
