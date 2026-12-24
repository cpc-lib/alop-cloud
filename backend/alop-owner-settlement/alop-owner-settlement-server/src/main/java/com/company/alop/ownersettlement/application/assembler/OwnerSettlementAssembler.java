package com.company.alop.ownersettlement.application.assembler;

import com.company.alop.ownersettlement.api.dto.OwnerOperatingAgreementDto;
import com.company.alop.ownersettlement.api.dto.OwnerPayableLinkDto;
import com.company.alop.ownersettlement.api.dto.OwnerSettlementBatchDto;
import com.company.alop.ownersettlement.api.dto.OwnerSettlementItemDto;
import com.company.alop.ownersettlement.api.dto.OwnerStatementDto;
import com.company.alop.ownersettlement.api.dto.PropertyOwnerDto;
import com.company.alop.ownersettlement.api.dto.SettlementRuleDto;
import com.company.alop.ownersettlement.domain.model.OwnerPayableLink;
import com.company.alop.ownersettlement.domain.owner.OwnerOperatingAgreement;
import com.company.alop.ownersettlement.domain.owner.PropertyOwner;
import com.company.alop.ownersettlement.domain.settlementbatch.OwnerSettlementBatch;
import com.company.alop.ownersettlement.domain.settlementbatch.OwnerSettlementItem;
import com.company.alop.ownersettlement.domain.settlementrule.SettlementRule;
import com.company.alop.ownersettlement.domain.statement.OwnerStatement;

/** Converts domain aggregates and value objects to API DTOs. */
public final class OwnerSettlementAssembler {

  public PropertyOwnerDto toDto(PropertyOwner owner) {
    return new PropertyOwnerDto(
        owner.id(), owner.tenantId(), owner.ownerNo(), owner.ownerType(), owner.ownerName(),
        owner.taxNo(), owner.status(), owner.version(), owner.createdAt(), owner.updatedAt());
  }

  public OwnerOperatingAgreementDto toDto(OwnerOperatingAgreement a) {
    return new OwnerOperatingAgreementDto(
        a.id(), a.tenantId(), a.ownerId(), a.assetId(), a.agreementNo(),
        a.effectiveFrom(), a.effectiveTo(), a.status(), a.version(), a.createdAt(), a.updatedAt());
  }

  public SettlementRuleDto toDto(SettlementRule r) {
    return new SettlementRuleDto(
        r.id(), r.tenantId(), r.ownerOperatingAgreementId(), r.ruleType(), r.ruleJson(),
        r.effectiveFrom(), r.effectiveTo(), r.versionNo(), r.status());
  }

  public OwnerSettlementItemDto toDto(OwnerSettlementItem i) {
    return new OwnerSettlementItemDto(
        i.id(), i.tenantId(), i.batchId(), i.source().sourceType(), i.source().sourceId(),
        i.category(), i.grossAmount().value(), i.deductionAmount().value(),
        i.settlementAmount().value(), i.calculationTraceJson());
  }

  public OwnerSettlementBatchDto toDto(OwnerSettlementBatch b) {
    return new OwnerSettlementBatchDto(
        b.id(), b.tenantId(), b.batchNo(), b.ownerId(), b.batchType(), b.originalBatchId(),
        b.periodStart(), b.periodEnd(), b.grossEligibleAmount().value(), b.deductionAmount().value(),
        b.payableAmount().value(), b.currency(), b.status(), b.version(), b.createdAt(), b.updatedAt(),
        b.items().stream().map(this::toDto).toList());
  }

  public OwnerPayableLinkDto toDto(OwnerPayableLink link) {
    if (link == null) {
      return null;
    }
    return new OwnerPayableLinkDto(
        link.statementId(), link.sourceType(), link.sourceId(),
        link.apPayableId(), link.status(), link.confirmedAt());
  }

  public OwnerStatementDto toDto(OwnerStatement s) {
    OwnerPayableLink link = s.payableLink();
    return new OwnerStatementDto(
        s.id(), s.tenantId(), s.statementNo(), s.ownerId(), s.periodStart(), s.periodEnd(),
        s.totalGrossAmount().value(), s.totalDeductionAmount().value(), s.totalPayableAmount().value(),
        s.currency(), s.status(), s.batchIds(),
        link == null ? null : link.apPayableId(),
        link == null ? null : link.status(),
        s.decisionReason(), s.version(), s.createdAt(), s.updatedAt());
  }
}
