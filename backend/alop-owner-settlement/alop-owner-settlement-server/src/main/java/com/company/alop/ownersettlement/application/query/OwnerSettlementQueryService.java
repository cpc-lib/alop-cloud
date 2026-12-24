package com.company.alop.ownersettlement.application.query;

import com.company.alop.ownersettlement.api.dto.EligibilityPreviewDto;
import com.company.alop.ownersettlement.api.dto.OwnerPayableLinkDto;
import com.company.alop.ownersettlement.api.dto.OwnerSettlement360Dto;
import com.company.alop.ownersettlement.api.dto.OwnerSettlementBatchDto;
import com.company.alop.ownersettlement.api.dto.PropertyOwnerDto;
import com.company.alop.ownersettlement.api.enums.OwnerSettlementStatus;
import com.company.alop.ownersettlement.api.enums.SettlementLineCategory;
import com.company.alop.ownersettlement.application.assembler.OwnerSettlementAssembler;
import com.company.alop.ownersettlement.domain.eligibility.EligibleSourceFact;
import com.company.alop.ownersettlement.domain.eligibility.SourceEligibilityGuard;
import com.company.alop.ownersettlement.domain.model.DateRange;
import com.company.alop.ownersettlement.domain.model.MoneyAmount;
import com.company.alop.ownersettlement.domain.owner.OwnerOperatingAgreement;
import com.company.alop.ownersettlement.domain.owner.PropertyOwner;
import com.company.alop.ownersettlement.domain.repository.ConsumedSourceRepository;
import com.company.alop.ownersettlement.domain.repository.OwnerOperatingAgreementRepository;
import com.company.alop.ownersettlement.domain.repository.OwnerSettlementBatchRepository;
import com.company.alop.ownersettlement.domain.repository.OwnerStatementRepository;
import com.company.alop.ownersettlement.domain.repository.PropertyOwnerRepository;
import com.company.alop.ownersettlement.domain.repository.SettlementRuleRepository;
import com.company.alop.ownersettlement.domain.settlementrule.SettlementRule;
import com.company.alop.ownersettlement.domain.specification.SourceFactEligibilitySpecification;
import com.company.alop.ownersettlement.domain.statement.OwnerStatement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Tenant-scoped read/query service for Owner Settlement (List, Get, EligibilityPreview, 360). */
public final class OwnerSettlementQueryService {

  private final PropertyOwnerRepository ownerRepository;
  private final OwnerOperatingAgreementRepository agreementRepository;
  private final SettlementRuleRepository ruleRepository;
  private final OwnerSettlementBatchRepository batchRepository;
  private final OwnerStatementRepository statementRepository;
  private final ConsumedSourceRepository consumedSourceRepository;
  private final OwnerSettlementAssembler assembler;
  private final SourceFactEligibilitySpecification eligibilitySpec = new SourceFactEligibilitySpecification();

  public OwnerSettlementQueryService(
      PropertyOwnerRepository ownerRepository,
      OwnerOperatingAgreementRepository agreementRepository,
      SettlementRuleRepository ruleRepository,
      OwnerSettlementBatchRepository batchRepository,
      OwnerStatementRepository statementRepository,
      ConsumedSourceRepository consumedSourceRepository,
      OwnerSettlementAssembler assembler) {
    this.ownerRepository = Objects.requireNonNull(ownerRepository);
    this.agreementRepository = Objects.requireNonNull(agreementRepository);
    this.ruleRepository = Objects.requireNonNull(ruleRepository);
    this.batchRepository = Objects.requireNonNull(batchRepository);
    this.statementRepository = Objects.requireNonNull(statementRepository);
    this.consumedSourceRepository = Objects.requireNonNull(consumedSourceRepository);
    this.assembler = Objects.requireNonNull(assembler);
  }

  public List<PropertyOwnerDto> listOwners(long tenantId) {
    return ownerRepository.findByTenant(tenantId).stream().map(assembler::toDto).toList();
  }

  public Optional<PropertyOwnerDto> getOwner(long tenantId, long ownerId) {
    return ownerRepository.findById(tenantId, ownerId).map(assembler::toDto);
  }

  public List<OwnerSettlementBatchDto> listBatches(long tenantId, Long ownerId, OwnerSettlementStatus status) {
    return batchRepository.findByTenant(tenantId, ownerId, status).stream().map(assembler::toDto).toList();
  }

  public Optional<OwnerSettlementBatchDto> getBatch(long tenantId, long batchId) {
    return batchRepository.findById(tenantId, batchId).map(assembler::toDto);
  }

  public Optional<OwnerSettlement360Dto> getOwnerSettlement360(long tenantId, long ownerId) {
    Optional<PropertyOwner> ownerOpt = ownerRepository.findById(tenantId, ownerId);
    if (ownerOpt.isEmpty()) {
      return Optional.empty();
    }
    List<OwnerOperatingAgreement> agreements = agreementRepository.findByOwner(tenantId, ownerId);
    List<SettlementRule> rules = agreements.stream()
        .flatMap(a -> ruleRepository.findByAgreement(tenantId, a.id()).stream())
        .toList();
    List<OwnerStatement> statements = statementRepository.findByOwner(tenantId, ownerId);
    List<OwnerPayableLinkDto> payableLinks = statements.stream()
        .map(OwnerStatement::payableLink)
        .filter(Objects::nonNull)
        .map(assembler::toDto)
        .toList();
    return Optional.of(new OwnerSettlement360Dto(
        assembler.toDto(ownerOpt.get()),
        agreements.stream().map(assembler::toDto).toList(),
        rules.stream().map(assembler::toDto).toList(),
        batchRepository.findByTenant(tenantId, ownerId, null).stream().map(assembler::toDto).toList(),
        statements.stream().map(assembler::toDto).toList(),
        payableLinks));
  }

  /** Dry-run eligibility preview without persisting or reserving any source facts. */
  public EligibilityPreviewDto previewEligibility(
      long tenantId,
      long ownerId,
      LocalDate periodStart,
      LocalDate periodEnd,
      List<EligibleSourceFact> candidateFacts) {
    DateRange period = new DateRange(periodStart, periodEnd);
    List<OwnerOperatingAgreement> agreements = agreementRepository.findByOwner(tenantId, ownerId);
    List<SettlementRule> rules = agreements.stream()
        .flatMap(a -> ruleRepository.findByAgreement(tenantId, a.id()).stream())
        .toList();
    SourceEligibilityGuard guard =
        new SourceEligibilityGuard(consumedSourceRepository.findConsumedKeys(tenantId, ownerId));

    int eligibleCount = 0;
    int rejectedCount = 0;
    MoneyAmount estimatedGross = MoneyAmount.ZERO;
    List<EligibilityPreviewDto.CandidateSummary> summaries = new ArrayList<>();

    for (EligibleSourceFact fact : candidateFacts) {
      SourceFactEligibilitySpecification.CheckOutcome check =
          eligibilitySpec.evaluate(fact, period, agreements, rules, guard);
      if (check.eligible()) {
        eligibleCount++;
        if (fact.category() == SettlementLineCategory.REVENUE) {
          estimatedGross = estimatedGross.add(fact.amount());
        }
      } else {
        rejectedCount++;
      }
      summaries.add(new EligibilityPreviewDto.CandidateSummary(
          fact.source().sourceType().name(),
          fact.source().sourceId(),
          fact.assetId(),
          fact.businessDate(),
          fact.amount().value(),
          check.eligible(),
          check.reason()));
    }

    return new EligibilityPreviewDto(
        tenantId, ownerId, periodStart, periodEnd,
        eligibleCount, rejectedCount, estimatedGross.value(), summaries);
  }
}
