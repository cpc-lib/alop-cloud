package com.company.alop.billing.infrastructure.persistence.converter;

import com.company.alop.billing.api.enums.BillingPlanStatus;
import com.company.alop.billing.api.enums.CalculationType;
import com.company.alop.billing.api.enums.ChargeType;
import com.company.alop.billing.domain.billingplan.BillingPlan;
import com.company.alop.billing.domain.billingrule.BillingRule;
import com.company.alop.billing.domain.billingrule.BillingRuleStatus;
import com.company.alop.billing.infrastructure.persistence.entity.BillingPlanEntity;
import com.company.alop.billing.infrastructure.persistence.entity.BillingRuleEntity;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Locale;

/**
 * Bidirectional converter for {@link BillingPlan} and {@link BillingRule} persistence entities.
 */
public final class BillingPlanPersistenceConverter {

  private BillingPlanPersistenceConverter() {}

  public static BillingPlanEntity toEntity(BillingPlan plan, Instant generatedAt) {
    return new BillingPlanEntity(
        plan.id(),
        plan.tenantId(),
        plan.agreementId(),
        plan.planVersion(),
        plan.status().name(),
        LocalDateTime.ofInstant(generatedAt == null ? Instant.now() : generatedAt, ZoneOffset.UTC));
  }

  public static BillingPlan toDomain(BillingPlanEntity entity) {
    BillingPlan plan = new BillingPlan(
        entity.id(),
        entity.tenantId(),
        entity.agreementId(),
        entity.planVersion());
    if (entity.status() != null) {
      BillingPlanStatus target = BillingPlanStatus.valueOf(entity.status().trim().toUpperCase(Locale.ROOT));
      switch (target) {
        case DRAFT -> { }
        case ACTIVE -> plan.activate();
        case COMPLETED -> {
          plan.activate();
          plan.complete();
        }
        case CANCELLED -> plan.cancel();
      }
    }
    return plan;
  }

  public static BillingRuleEntity toRuleEntity(BillingRule rule) {
    return new BillingRuleEntity(
        rule.id(),
        rule.tenantId(),
        rule.agreementId(),
        rule.chargeType().name(),
        rule.calculationType().name(),
        rule.cycleMonths(),
        rule.unitPrice(),
        rule.quantity(),
        rule.chargeableAreaSnapshot(),
        rule.rateVersion(),
        rule.startDate(),
        rule.endDate(),
        rule.status().name(),
        rule.version());
  }

  public static BillingRule toDomainRule(BillingRuleEntity entity) {
    return new BillingRule(
        entity.id(),
        entity.tenantId(),
        entity.agreementId(),
        ChargeType.valueOf(entity.chargeType().trim().toUpperCase(Locale.ROOT)),
        CalculationType.valueOf(entity.calculationType().trim().toUpperCase(Locale.ROOT)),
        entity.cycleMonths(),
        entity.unitPrice(),
        entity.quantity(),
        entity.chargeableAreaSnapshot(),
        entity.rateVersion(),
        entity.startDate(),
        entity.endDate(),
        BillingRuleStatus.valueOf(entity.status().trim().toUpperCase(Locale.ROOT)),
        entity.version());
  }
}
