package com.company.alop.billing.domain.tariff;

import com.company.alop.billing.api.enums.TariffPricingMode;
import com.company.alop.billing.domain.model.BillingDomainException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class UtilityTariffPlan {
  private static final int MONEY_SCALE = 2;
  private final long id;
  private final long tenantId;
  private final String tariffCode;
  private final TariffPricingMode pricingMode;
  private final String currency;
  private final String unitCode;
  private final int versionNo;
  private final Instant effectiveFrom;
  private final Instant effectiveTo;
  private final List<TariffTier> tiers;

  public UtilityTariffPlan(long id, long tenantId, String tariffCode, TariffPricingMode pricingMode,
      List<TariffTier> tiers) {
    this(id, tenantId, tariffCode, pricingMode, "CNY", null, 1, Instant.MIN, null, tiers);
  }

  public UtilityTariffPlan(long id, long tenantId, String tariffCode, TariffPricingMode pricingMode,
      String currency, String unitCode, int versionNo, Instant effectiveFrom, Instant effectiveTo,
      List<TariffTier> tiers) {
    if (id <= 0 || tenantId <= 0 || tariffCode == null || tariffCode.isBlank() || pricingMode == null
        || currency == null || currency.trim().length() != 3 || versionNo <= 0 || effectiveFrom == null
        || (effectiveTo != null && !effectiveFrom.isBefore(effectiveTo)) || tiers == null || tiers.isEmpty()) {
      throw new BillingDomainException("UTILITY_TARIFF_PLAN_INVALID", "Utility tariff plan is invalid");
    }
    validateTiers(pricingMode, tiers);
    this.id = id;
    this.tenantId = tenantId;
    this.tariffCode = tariffCode.trim();
    this.pricingMode = pricingMode;
    this.currency = currency.trim().toUpperCase();
    this.unitCode = unitCode;
    this.versionNo = versionNo;
    this.effectiveFrom = effectiveFrom;
    this.effectiveTo = effectiveTo;
    this.tiers = List.copyOf(tiers);
  }

  public BigDecimal calculate(BigDecimal usage) {
    requireUsage(usage);
    if (pricingMode == TariffPricingMode.TIME_OF_USE) {
      throw new BillingDomainException("UTILITY_TOU_USAGE_REQUIRED", "Time-of-use usage buckets are required");
    }
    BigDecimal total = BigDecimal.ZERO;
    BigDecimal previous = BigDecimal.ZERO;
    for (TariffTier tier : tiers) {
      BigDecimal upper = tier.upperBound();
      BigDecimal segment = upper == null
          ? usage.subtract(previous).max(BigDecimal.ZERO)
          : usage.min(upper).subtract(previous).max(BigDecimal.ZERO);
      total = total.add(segment.multiply(tier.unitPrice()));
      if (upper == null || usage.compareTo(upper) <= 0) {
        break;
      }
      previous = upper;
    }
    return total.setScale(MONEY_SCALE, RoundingMode.HALF_UP);
  }

  public BigDecimal calculateTimeOfUse(Map<String, BigDecimal> usageByBucket) {
    if (pricingMode != TariffPricingMode.TIME_OF_USE || usageByBucket == null) {
      throw new BillingDomainException("UTILITY_TOU_USAGE_INVALID", "Time-of-use tariff requires bucket usage");
    }
    BigDecimal total = BigDecimal.ZERO;
    for (TariffTier tier : tiers) {
      BigDecimal usage = usageByBucket.getOrDefault(tier.tierCode(), BigDecimal.ZERO);
      requireUsage(usage);
      total = total.add(usage.multiply(tier.unitPrice()));
    }
    return total.setScale(MONEY_SCALE, RoundingMode.HALF_UP);
  }

  private static void requireUsage(BigDecimal usage) {
    if (usage == null || usage.signum() < 0) {
      throw new BillingDomainException("UTILITY_USAGE_INVALID", "Utility usage must not be negative");
    }
  }

  private static void validateTiers(TariffPricingMode mode, List<TariffTier> tiers) {
    if (mode == TariffPricingMode.FLAT && tiers.size() != 1) {
      throw new BillingDomainException("UTILITY_TARIFF_TIER_INVALID", "Flat tariff requires one rate");
    }
    if (mode == TariffPricingMode.TIERED) {
      BigDecimal previous = BigDecimal.ZERO;
      for (TariffTier tier : tiers) {
        if (tier.upperBound() != null && tier.upperBound().compareTo(previous) <= 0) {
          throw new BillingDomainException("UTILITY_TARIFF_TIER_INVALID", "Tier bounds must increase");
        }
        previous = Objects.requireNonNullElse(tier.upperBound(), previous);
      }
      if (tiers.get(tiers.size() - 1).upperBound() != null) {
        throw new BillingDomainException("UTILITY_TARIFF_TIER_INVALID", "Final tier must be open ended");
      }
    }
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public String tariffCode() { return tariffCode; }
  public TariffPricingMode pricingMode() { return pricingMode; }
  public String currency() { return currency; }
  public String unitCode() { return unitCode; }
  public int versionNo() { return versionNo; }
  public Instant effectiveFrom() { return effectiveFrom; }
  public Instant effectiveTo() { return effectiveTo; }
  public List<TariffTier> tiers() { return tiers; }
}
