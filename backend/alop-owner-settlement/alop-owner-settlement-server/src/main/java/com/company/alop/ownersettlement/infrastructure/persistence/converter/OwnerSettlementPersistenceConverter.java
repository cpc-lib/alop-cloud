package com.company.alop.ownersettlement.infrastructure.persistence.converter;

import com.company.alop.ownersettlement.api.enums.AgreementStatus;
import com.company.alop.ownersettlement.api.enums.OwnerPayableStatus;
import com.company.alop.ownersettlement.api.enums.OwnerSettlementStatus;
import com.company.alop.ownersettlement.api.enums.OwnerStatus;
import com.company.alop.ownersettlement.api.enums.OwnerType;
import com.company.alop.ownersettlement.api.enums.SettlementBatchType;
import com.company.alop.ownersettlement.api.enums.SettlementLineCategory;
import com.company.alop.ownersettlement.api.enums.SettlementRuleStatus;
import com.company.alop.ownersettlement.api.enums.SettlementRuleType;
import com.company.alop.ownersettlement.api.enums.SettlementSourceType;
import com.company.alop.ownersettlement.domain.model.MoneyAmount;
import com.company.alop.ownersettlement.domain.model.OwnerPayableLink;
import com.company.alop.ownersettlement.domain.model.SourceReference;
import com.company.alop.ownersettlement.domain.owner.OwnerOperatingAgreement;
import com.company.alop.ownersettlement.domain.owner.PropertyOwner;
import com.company.alop.ownersettlement.domain.settlementbatch.OwnerSettlementBatch;
import com.company.alop.ownersettlement.domain.settlementbatch.OwnerSettlementItem;
import com.company.alop.ownersettlement.domain.settlementrule.SettlementRule;
import com.company.alop.ownersettlement.domain.settlementrule.SettlementRuleSpec;
import com.company.alop.ownersettlement.domain.statement.OwnerStatement;
import com.company.alop.ownersettlement.infrastructure.persistence.entity.OwnerOperatingAgreementEntity;
import com.company.alop.ownersettlement.infrastructure.persistence.entity.OwnerSettlementBatchEntity;
import com.company.alop.ownersettlement.infrastructure.persistence.entity.OwnerSettlementItemEntity;
import com.company.alop.ownersettlement.infrastructure.persistence.entity.OwnerStatementEntity;
import com.company.alop.ownersettlement.infrastructure.persistence.entity.PropertyOwnerEntity;
import com.company.alop.ownersettlement.infrastructure.persistence.entity.SettlementRuleEntity;
import java.util.List;

/** Bidirectional converter between persistence entities and pure domain aggregates. */
public final class OwnerSettlementPersistenceConverter {

  public PropertyOwnerEntity toEntity(PropertyOwner d) {
    return new PropertyOwnerEntity(
        d.id(), d.tenantId(), d.ownerNo(), d.ownerType().name(), d.ownerName(),
        d.taxNo(), d.status().name(), d.version(), d.createdAt(), d.updatedAt());
  }

  public PropertyOwner toDomain(PropertyOwnerEntity e) {
    return new PropertyOwner(
        e.id(), e.tenantId(), e.ownerNo(), OwnerType.valueOf(e.ownerType()), e.ownerName(),
        e.taxNo(), OwnerStatus.valueOf(e.status()), e.version(), e.createdAt(), e.updatedAt());
  }

  public OwnerOperatingAgreementEntity toEntity(OwnerOperatingAgreement d) {
    return new OwnerOperatingAgreementEntity(
        d.id(), d.tenantId(), d.ownerId(), d.assetId(), d.agreementNo(),
        d.effectiveFrom(), d.effectiveTo(), d.status().name(), d.version(), d.createdAt(), d.updatedAt());
  }

  public OwnerOperatingAgreement toDomain(OwnerOperatingAgreementEntity e) {
    return new OwnerOperatingAgreement(
        e.id(), e.tenantId(), e.ownerId(), e.assetId(), e.agreementNo(),
        e.effectiveFrom(), e.effectiveTo(), AgreementStatus.valueOf(e.status()),
        e.version(), e.createdAt(), e.updatedAt());
  }

  public SettlementRuleEntity toEntity(SettlementRule d) {
    return new SettlementRuleEntity(
        d.id(), d.tenantId(), d.ownerOperatingAgreementId(), d.ruleType().name(), d.ruleJson(),
        d.effectiveFrom(), d.effectiveTo(), d.versionNo(), d.status().name());
  }

  public SettlementRule toDomain(SettlementRuleEntity e, SettlementRuleSpec spec) {
    return new SettlementRule(
        e.id(), e.tenantId(), e.ownerOperatingAgreementId(), SettlementRuleType.valueOf(e.ruleType()),
        e.ruleJson(), spec, e.effectiveFrom(), e.effectiveTo(), e.versionNo(),
        SettlementRuleStatus.valueOf(e.status()));
  }

  public OwnerSettlementItemEntity toEntity(OwnerSettlementItem d) {
    return new OwnerSettlementItemEntity(
        d.id(), d.tenantId(), d.batchId(), d.source().sourceType().name(), d.source().sourceId(),
        d.category().name(), d.grossAmount().value(), d.deductionAmount().value(),
        d.settlementAmount().value(), d.calculationTraceJson());
  }

  public OwnerSettlementItem toDomain(OwnerSettlementItemEntity e) {
    return new OwnerSettlementItem(
        e.id(), e.tenantId(), e.batchId(),
        SourceReference.of(SettlementSourceType.valueOf(e.sourceType()), e.sourceId()),
        SettlementLineCategory.valueOf(e.category()),
        MoneyAmount.of(e.grossAmount()), MoneyAmount.of(e.deductionAmount()),
        MoneyAmount.of(e.settlementAmount()), e.calculationTraceJson());
  }

  public OwnerSettlementBatchEntity toEntity(OwnerSettlementBatch d) {
    return new OwnerSettlementBatchEntity(
        d.id(), d.tenantId(), d.batchNo(), d.ownerId(), d.batchType().name(), d.originalBatchId(),
        d.periodStart(), d.periodEnd(), d.grossEligibleAmount().value(), d.deductionAmount().value(),
        d.payableAmount().value(), d.currency(), d.status().name(), d.version(), d.createdAt(), d.updatedAt());
  }

  public OwnerSettlementBatch toDomain(OwnerSettlementBatchEntity e, List<OwnerSettlementItemEntity> itemEntities) {
    List<OwnerSettlementItem> items = itemEntities == null ? List.of()
        : itemEntities.stream().map(this::toDomain).toList();
    return new OwnerSettlementBatch(
        e.id(), e.tenantId(), e.batchNo(), e.ownerId(), SettlementBatchType.valueOf(e.batchType()),
        e.originalBatchId(), e.periodStart(), e.periodEnd(),
        MoneyAmount.of(e.grossEligibleAmount()), MoneyAmount.of(e.deductionAmount()),
        MoneyAmount.of(e.payableAmount()), e.currency(), OwnerSettlementStatus.valueOf(e.status()),
        e.version(), e.createdAt(), e.updatedAt(), items);
  }

  public OwnerStatementEntity toEntity(OwnerStatement d) {
    OwnerPayableLink link = d.payableLink();
    return new OwnerStatementEntity(
        d.id(), d.tenantId(), d.statementNo(), d.ownerId(), d.periodStart(), d.periodEnd(),
        d.totalGrossAmount().value(), d.totalDeductionAmount().value(), d.totalPayableAmount().value(),
        d.currency(), d.batchIds(), d.status().name(),
        link == null ? null : link.apPayableId(),
        link == null ? null : link.status().name(),
        link == null ? null : link.confirmedAt(),
        d.decisionReason(), d.version(), d.createdAt(), d.updatedAt());
  }

  public OwnerStatement toDomain(OwnerStatementEntity e) {
    OwnerPayableLink link = null;
    if (e.apPayableStatus() != null) {
      link = new OwnerPayableLink(
          e.id(), OwnerPayableLink.AP_SOURCE_TYPE, Long.toString(e.id()),
          e.apPayableId(), OwnerPayableStatus.valueOf(e.apPayableStatus()), e.apConfirmedAt());
    }
    return new OwnerStatement(
        e.id(), e.tenantId(), e.statementNo(), e.ownerId(), e.periodStart(), e.periodEnd(),
        MoneyAmount.of(e.totalGrossAmount()), MoneyAmount.of(e.totalDeductionAmount()),
        MoneyAmount.of(e.totalPayableAmount()), e.currency(), e.batchIds(),
        OwnerSettlementStatus.valueOf(e.status()), link, e.decisionReason(),
        e.version(), e.createdAt(), e.updatedAt());
  }
}
