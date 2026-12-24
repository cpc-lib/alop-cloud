package com.company.alop.billing.infrastructure.persistence.converter;

import com.company.alop.billing.api.enums.TariffPricingMode;
import com.company.alop.billing.api.enums.UtilityUsagePeriodStatus;
import com.company.alop.billing.domain.tariff.TariffTier;
import com.company.alop.billing.domain.tariff.UtilityTariffPlan;
import com.company.alop.billing.domain.utility.UtilityUsagePeriod;
import com.company.alop.billing.infrastructure.persistence.entity.UtilityTariffPlanEntity;
import com.company.alop.billing.infrastructure.persistence.entity.UtilityUsagePeriodEntity;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;

/**
 * Bidirectional converter for {@link UtilityTariffPlan} and {@link UtilityUsagePeriod} entities.
 */
public final class UtilityPersistenceConverter {

  private UtilityPersistenceConverter() {}

  public static UtilityTariffPlanEntity toEntity(UtilityTariffPlan plan, String utilityType, String status) {
    return new UtilityTariffPlanEntity(
        plan.id(),
        plan.tenantId(),
        plan.tariffCode(),
        utilityType,
        plan.pricingMode().name(),
        plan.currency(),
        plan.unitCode(),
        plan.versionNo(),
        plan.effectiveFrom() == Instant.MIN
            ? LocalDateTime.of(1970, 1, 1, 0, 0)
            : LocalDateTime.ofInstant(plan.effectiveFrom(), ZoneOffset.UTC),
        plan.effectiveTo() == null ? null : LocalDateTime.ofInstant(plan.effectiveTo(), ZoneOffset.UTC),
        status == null ? "ACTIVE" : status);
  }

  public static UtilityTariffPlan toDomain(UtilityTariffPlanEntity entity, List<TariffTier> tiers) {
    return new UtilityTariffPlan(
        entity.id(),
        entity.tenantId(),
        entity.tariffCode(),
        TariffPricingMode.valueOf(entity.pricingMode().trim().toUpperCase(Locale.ROOT)),
        entity.currency(),
        entity.unitCode(),
        entity.versionNo(),
        entity.effectiveFrom().toInstant(ZoneOffset.UTC),
        entity.effectiveTo() == null ? null : entity.effectiveTo().toInstant(ZoneOffset.UTC),
        tiers);
  }

  public static UtilityUsagePeriodEntity toUsageEntity(UtilityUsagePeriod period) {
    return new UtilityUsagePeriodEntity(
        period.id(),
        period.tenantId(),
        period.agreementId(),
        period.agreementItemId(),
        period.resourceUnitId(),
        period.meterId(),
        period.utilityType(),
        LocalDateTime.ofInstant(period.periodStart(), ZoneOffset.UTC),
        LocalDateTime.ofInstant(period.periodEnd(), ZoneOffset.UTC),
        period.startReadingId(),
        period.endReadingId(),
        period.startValue(),
        period.endValue(),
        period.meterMultiplier(),
        null,
        period.tariffPlanId(),
        period.tariffVersion(),
        period.calculationTraceJson(),
        period.status().name());
  }

  public static UtilityUsagePeriod toDomainUsage(UtilityUsagePeriodEntity entity) {
    UtilityUsagePeriod period = new UtilityUsagePeriod(
        entity.id(),
        entity.tenantId(),
        entity.agreementId(),
        entity.agreementItemId(),
        entity.resourceUnitId(),
        entity.meterId(),
        entity.utilityType(),
        entity.periodStart().toInstant(ZoneOffset.UTC),
        entity.periodEnd().toInstant(ZoneOffset.UTC),
        entity.startReadingId(),
        entity.endReadingId(),
        entity.startValue(),
        entity.endValue(),
        entity.meterMultiplier(),
        entity.allocationFactor(),
        entity.tariffPlanId(),
        entity.tariffVersion(),
        entity.calculationTraceJson());
    if (entity.status() != null) {
      UtilityUsagePeriodStatus target = UtilityUsagePeriodStatus.valueOf(
          entity.status().trim().toUpperCase(Locale.ROOT));
      switch (target) {
        case DRAFT -> { }
        case CALCULATED -> period.calculate();
        case REVIEW_REQUIRED -> {
          period.calculate();
          period.requireReview();
        }
        case VERIFIED -> {
          period.calculate();
          period.verify();
        }
        case BILLED -> {
          period.calculate();
          period.verify();
          period.bill();
        }
        case CORRECTED -> {
          period.calculate();
          period.verify();
          period.bill();
          period.correct();
        }
        case CANCELLED -> period.cancel();
      }
    }
    return period;
  }
}
