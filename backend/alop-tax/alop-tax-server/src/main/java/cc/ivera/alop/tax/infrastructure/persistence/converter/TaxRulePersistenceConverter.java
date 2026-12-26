package cc.ivera.alop.tax.infrastructure.persistence.converter;

import cc.ivera.alop.tax.api.enums.TaxMode;
import cc.ivera.alop.tax.api.enums.TaxRuleStatus;
import cc.ivera.alop.tax.domain.taxrule.TaxRule;
import cc.ivera.alop.tax.infrastructure.persistence.entity.TaxRuleEntity;
import cc.ivera.alop.tax.infrastructure.persistence.entity.TaxRuleRowEntity;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Converts between {@link TaxRule}, {@link TaxRuleEntity}, and raw MyBatis row maps.
 */
public final class TaxRulePersistenceConverter {

  private TaxRulePersistenceConverter() {
  }

  public static TaxRuleEntity toEntity(TaxRule rule, Instant now) {
    Objects.requireNonNull(rule, "rule must not be null");
    LocalDateTime ts = toUtc(Objects.requireNonNull(now, "now must not be null"));
    return new TaxRuleEntity(
        rule.id(),
        rule.tenantId(),
        rule.jurisdictionCode(),
        rule.taxCategoryCode(),
        rule.taxMode().name(),
        rule.taxRate().setScale(8, RoundingMode.HALF_UP),
        toUtc(rule.effectiveFrom()),
        toUtc(rule.effectiveUntil()),
        rule.versionNo(),
        rule.status().name(),
        ts,
        ts);
  }

  public static TaxRule toDomain(TaxRuleEntity entity) {
    Objects.requireNonNull(entity, "entity must not be null");
    return TaxRule.reconstitute(
        entity.id(),
        entity.tenantId(),
        entity.jurisdictionCode(),
        entity.taxCategoryCode(),
        parseTaxMode(entity.taxMode()),
        entity.taxRate(),
        toInstant(entity.effectiveFrom()),
        toInstantNullable(entity.effectiveTo()),
        entity.versionNo(),
        TaxRuleStatus.valueOf(entity.status().trim().toUpperCase(Locale.ROOT)));
  }

  public static TaxRule fromRowEntity(TaxRuleRowEntity row) {
    Objects.requireNonNull(row, "row must not be null");
    return TaxRule.reconstitute(
        row.getId(),
        row.getTenantId(),
        row.getJurisdictionCode(),
        row.getTaxCategoryCode(),
        parseTaxMode(row.getTaxMode()),
        row.getTaxRate() == null ? BigDecimal.ZERO : row.getTaxRate(),
        toInstant(row.getEffectiveFrom()),
        toInstantNullable(row.getEffectiveTo()),
        row.getVersionNo() == null ? 0 : row.getVersionNo(),
        TaxRuleStatus.valueOf(row.getStatus().trim().toUpperCase(Locale.ROOT)));
  }

  public static TaxRule fromRowMap(Map<String, Object> row) {
    Objects.requireNonNull(row, "row must not be null");
    long id = ((Number) col(row, "id")).longValue();
    long tenantId = ((Number) col(row, "tenant_id")).longValue();
    String jurisdiction = (String) col(row, "jurisdiction_code");
    String category = (String) col(row, "tax_category_code");
    TaxMode mode = parseTaxMode((String) col(row, "tax_mode"));
    BigDecimal rate = toBigDecimal(col(row, "tax_rate"));
    Instant effectiveFrom = toInstant(col(row, "effective_from"));
    Instant effectiveTo = toInstantNullable(col(row, "effective_to"));
    int versionNo = ((Number) col(row, "version_no")).intValue();
    TaxRuleStatus status = TaxRuleStatus.valueOf(((String) col(row, "status")).trim().toUpperCase(Locale.ROOT));
    return TaxRule.reconstitute(
        id, tenantId, jurisdiction, category, mode, rate, effectiveFrom, effectiveTo, versionNo, status);
  }

  public static TaxMode parseTaxMode(String raw) {
    Objects.requireNonNull(raw, "taxMode must not be null");
    return switch (raw.trim().toUpperCase(Locale.ROOT)) {
      case "EXCLUSIVE", "TAX_EXCLUSIVE" -> TaxMode.TAX_EXCLUSIVE;
      case "INCLUSIVE", "TAX_INCLUSIVE" -> TaxMode.TAX_INCLUSIVE;
      case "NON_TAXABLE", "TAX_EXEMPT" -> TaxMode.NON_TAXABLE;
      default -> throw new IllegalArgumentException("Unsupported taxMode: " + raw);
    };
  }

  public static LocalDateTime toUtc(Instant instant) {
    return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static Instant toInstant(Object val) {
    if (val instanceof Instant i) return i;
    if (val instanceof Timestamp ts) return ts.toInstant();
    if (val instanceof LocalDateTime ldt) return ldt.toInstant(ZoneOffset.UTC);
    throw new IllegalStateException("Unexpected temporal value: " + val);
  }

  private static Instant toInstantNullable(Object val) {
    return val == null ? null : toInstant(val);
  }

  private static BigDecimal toBigDecimal(Object val) {
    if (val instanceof BigDecimal bd) return bd;
    return val == null ? BigDecimal.ZERO : new BigDecimal(val.toString());
  }

  private static Object col(Map<String, Object> row, String key) {
    return row.containsKey(key) ? row.get(key) : row.get(key.toUpperCase(Locale.ROOT));
  }
}
