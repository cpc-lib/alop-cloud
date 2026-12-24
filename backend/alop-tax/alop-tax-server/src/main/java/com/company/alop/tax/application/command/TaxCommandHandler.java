package com.company.alop.tax.application.command;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.tax.api.dto.TaxCategoryDto;
import com.company.alop.tax.api.dto.TaxRuleDto;
import com.company.alop.tax.api.enums.TaxRuleStatus;
import com.company.alop.tax.application.assembler.TaxDtoAssembler;
import com.company.alop.tax.domain.event.TaxCategoryChangedDomainEvent;
import com.company.alop.tax.domain.event.TaxRulePublishedDomainEvent;
import com.company.alop.tax.domain.event.TaxRuleStatusChangedDomainEvent;
import com.company.alop.tax.domain.model.TaxErrors;
import com.company.alop.tax.domain.policy.TaxRuleStateMachine;
import com.company.alop.tax.domain.policy.TaxScopePolicy;
import com.company.alop.tax.domain.repository.TaxCategoryRepository;
import com.company.alop.tax.domain.repository.TaxRuleRepository;
import com.company.alop.tax.domain.specification.TaxRuleOverlapSpecification;
import com.company.alop.tax.domain.specification.TaxRuleParameterSpecification;
import com.company.alop.tax.domain.taxcategory.TaxCategory;
import com.company.alop.tax.domain.taxrule.TaxRule;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Application command handler coordinating tax category and tax rule lifecycle invariants,
 * scope isolation, overlap validation, optimistic CAS updates, and domain event emission.
 */
public class TaxCommandHandler {

  private final TaxRuleRepository ruleRepository;
  private final TaxCategoryRepository categoryRepository;
  private final TaxEventPublisherPort eventPublisher;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public TaxCommandHandler(
      TaxRuleRepository ruleRepository,
      TaxCategoryRepository categoryRepository,
      TaxEventPublisherPort eventPublisher,
      LongSupplier idGenerator,
      Clock clock) {
    this.ruleRepository = Objects.requireNonNull(ruleRepository, "ruleRepository must not be null");
    this.categoryRepository = Objects.requireNonNull(categoryRepository, "categoryRepository must not be null");
    this.eventPublisher = Objects.requireNonNull(eventPublisher, "eventPublisher must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public TaxCategoryDto handle(TaxCommands.CreateTaxCategoryCommand cmd) {
    Objects.requireNonNull(cmd, "command must not be null");
    TaxScopePolicy.requireManageAccess(
        cmd.actorTenantId(), cmd.platformAdmin(), TaxScopePolicy.PLATFORM_TENANT_ID);

    TaxCategory category = TaxCategory.active(
        idGenerator.getAsLong(),
        TaxScopePolicy.PLATFORM_TENANT_ID,
        cmd.categoryCode(),
        cmd.categoryName());
    categoryRepository.save(category);
    eventPublisher.publish(new TaxCategoryChangedDomainEvent(
        UUID.randomUUID().toString(),
        category.tenantId(),
        category.id(),
        category.categoryCode(),
        category.categoryName(),
        true,
        clock.instant()));
    return TaxDtoAssembler.toDto(category);
  }

  public TaxCategoryDto handle(TaxCommands.DeactivateTaxCategoryCommand cmd) {
    Objects.requireNonNull(cmd, "command must not be null");
    TaxCategory category = categoryRepository.findById(cmd.actorTenantId(), cmd.categoryId())
        .or(() -> cmd.platformAdmin()
            ? categoryRepository.findById(TaxScopePolicy.PLATFORM_TENANT_ID, cmd.categoryId())
            : java.util.Optional.empty())
        .orElseThrow(() -> new BusinessException(TaxErrors.CATEGORY_NOT_FOUND));

    TaxScopePolicy.requireManageAccess(cmd.actorTenantId(), cmd.platformAdmin(), category.tenantId());
    category.deactivate();
    categoryRepository.updateActiveStatus(category.tenantId(), category.id(), false);
    eventPublisher.publish(new TaxCategoryChangedDomainEvent(
        UUID.randomUUID().toString(),
        category.tenantId(),
        category.id(),
        category.categoryCode(),
        category.categoryName(),
        false,
        clock.instant()));
    return TaxDtoAssembler.toDto(category);
  }

  public TaxRuleDto handle(TaxCommands.CreateTaxRuleCommand cmd) {
    Objects.requireNonNull(cmd, "command must not be null");
    TaxScopePolicy.requireManageAccess(cmd.actorTenantId(), cmd.platformAdmin(), cmd.targetTenantId());
    TaxRuleParameterSpecification.validate(
        cmd.targetTenantId(),
        cmd.jurisdictionCode(),
        cmd.taxCategoryCode(),
        cmd.taxMode(),
        cmd.taxRate(),
        cmd.effectiveFrom(),
        cmd.effectiveUntil());

    categoryRepository.findByCode(cmd.targetTenantId(), cmd.taxCategoryCode().trim())
        .filter(TaxCategory::active)
        .orElseThrow(() -> new BusinessException(TaxErrors.CATEGORY_NOT_FOUND));

    int nextVersion = ruleRepository.nextVersionNo(
        cmd.targetTenantId(), cmd.jurisdictionCode().trim(), cmd.taxCategoryCode().trim());
    TaxRule draft = TaxRule.draft(
        idGenerator.getAsLong(),
        cmd.targetTenantId(),
        cmd.jurisdictionCode(),
        cmd.taxCategoryCode(),
        cmd.taxMode(),
        cmd.taxRate(),
        cmd.effectiveFrom(),
        cmd.effectiveUntil(),
        nextVersion);

    List<TaxRule> existingActive = ruleRepository.findActiveForScope(
        draft.tenantId(), draft.jurisdictionCode(), draft.taxCategoryCode());
    TaxRuleOverlapSpecification.requireNoActiveOverlap(draft, existingActive);

    ruleRepository.save(draft);
    return TaxDtoAssembler.toDto(draft);
  }

  public TaxRuleDto handle(TaxCommands.PublishTaxRuleCommand cmd) {
    Objects.requireNonNull(cmd, "command must not be null");
    TaxScopePolicy.requireManageAccess(cmd.actorTenantId(), cmd.platformAdmin(), cmd.targetTenantId());

    TaxRule rule = ruleRepository.findById(cmd.targetTenantId(), cmd.ruleId())
        .orElseThrow(() -> new BusinessException(TaxErrors.RULE_NOT_EFFECTIVE));
    if (rule.versionNo() != cmd.expectedVersionNo()) {
      throw new BusinessException(TaxErrors.VERSION_CONFLICT);
    }
    if (rule.status() != TaxRuleStatus.DRAFT && rule.status() != TaxRuleStatus.PENDING_APPROVAL) {
      throw new BusinessException(TaxErrors.IMMUTABLE_RULE);
    }

    List<TaxRule> existingActive = ruleRepository.findActiveForScope(
        rule.tenantId(), rule.jurisdictionCode(), rule.taxCategoryCode());
    TaxRuleOverlapSpecification.requireNoActiveOverlap(rule, existingActive);

    Instant now = clock.instant();
    if (!ruleRepository.updateStatusCas(
        rule.tenantId(), rule.id(), cmd.expectedVersionNo(), rule.status(), TaxRuleStatus.ACTIVE, now)) {
      throw new BusinessException(TaxErrors.VERSION_CONFLICT);
    }
    if (rule.status() == TaxRuleStatus.DRAFT) {
      rule.publish(now);
    }
    eventPublisher.publish(TaxRulePublishedDomainEvent.from(UUID.randomUUID().toString(), rule, now));
    return new TaxRuleDto(
        rule.id(),
        rule.tenantId(),
        rule.jurisdictionCode(),
        rule.taxCategoryCode(),
        rule.taxMode(),
        rule.taxRate(),
        rule.effectiveFrom(),
        rule.effectiveUntil(),
        rule.versionNo(),
        TaxRuleStatus.ACTIVE);
  }

  public TaxRuleDto transitionStatus(
      TaxCommands.ChangeTaxRuleStatusCommand cmd, TaxRuleStatus targetStatus) {
    Objects.requireNonNull(cmd, "command must not be null");
    Objects.requireNonNull(targetStatus, "targetStatus must not be null");
    TaxScopePolicy.requireManageAccess(cmd.actorTenantId(), cmd.platformAdmin(), cmd.targetTenantId());

    TaxRule rule = ruleRepository.findById(cmd.targetTenantId(), cmd.ruleId())
        .orElseThrow(() -> new BusinessException(TaxErrors.RULE_NOT_EFFECTIVE));
    if (rule.versionNo() != cmd.expectedVersionNo()) {
      throw new BusinessException(TaxErrors.VERSION_CONFLICT);
    }
    TaxRuleStateMachine.validateTransition(rule.status(), targetStatus);

    Instant now = clock.instant();
    if (!ruleRepository.updateStatusCas(
        rule.tenantId(), rule.id(), cmd.expectedVersionNo(), rule.status(), targetStatus, now)) {
      throw new BusinessException(TaxErrors.VERSION_CONFLICT);
    }
    eventPublisher.publish(TaxRuleStatusChangedDomainEvent.forTransition(
        UUID.randomUUID().toString(),
        rule.tenantId(),
        rule.id(),
        rule.versionNo(),
        rule.status(),
        targetStatus,
        cmd.reason(),
        now));
    return new TaxRuleDto(
        rule.id(),
        rule.tenantId(),
        rule.jurisdictionCode(),
        rule.taxCategoryCode(),
        rule.taxMode(),
        rule.taxRate(),
        rule.effectiveFrom(),
        rule.effectiveUntil(),
        rule.versionNo(),
        targetStatus);
  }
}
