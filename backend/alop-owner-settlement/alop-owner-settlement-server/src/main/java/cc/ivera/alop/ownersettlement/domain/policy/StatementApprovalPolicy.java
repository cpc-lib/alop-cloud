package cc.ivera.alop.ownersettlement.domain.policy;

import cc.ivera.alop.ownersettlement.api.enums.OwnerSettlementStatus;
import cc.ivera.alop.ownersettlement.domain.model.OwnerSettlementDomainException;
import cc.ivera.alop.ownersettlement.domain.model.OwnerSettlementErrors;
import cc.ivera.alop.ownersettlement.domain.statement.OwnerStatement;

/** Enforces statement approval gate before AP OwnerPayable creation (INV-OS-3). */
public final class StatementApprovalPolicy {

  public void assertEligibleForPayableCreation(OwnerStatement statement) {
    if (statement.status() != OwnerSettlementStatus.APPROVED) {
      throw new OwnerSettlementDomainException(
          OwnerSettlementErrors.OS_STATEMENT_NOT_APPROVABLE,
          false,
          "OwnerPayable requires an APPROVED statement, found status=" + statement.status());
    }
  }
}
