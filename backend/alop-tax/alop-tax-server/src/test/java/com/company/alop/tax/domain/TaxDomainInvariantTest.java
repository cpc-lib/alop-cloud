package com.company.alop.tax.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.tax.api.enums.AmountMode;
import com.company.alop.tax.api.enums.TaxMode;
import com.company.alop.tax.api.enums.TaxRuleStatus;
import com.company.alop.tax.domain.service.TaxCalculator;
import com.company.alop.tax.domain.taxcategory.TaxCategory;
import com.company.alop.tax.domain.taxsnapshot.TaxSnapshot;
import com.company.alop.tax.domain.taxrule.TaxRule;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class TaxDomainInvariantTest {

  private static final Instant FROM = Instant.parse("2027-01-01T00:00:00Z");
  private static final Instant UNTIL = Instant.parse("2027-07-01T00:00:00Z");

  @Test
  void calculatesExclusiveTaxAndBalancesGross() {
    TaxRule rule = TaxRule.draft(1L, 10L, "CN", "RENT", TaxMode.TAX_EXCLUSIVE,
        new BigDecimal("0.13"), FROM, UNTIL, 1);

    var result = TaxCalculator.calculate(rule, new BigDecimal("100.00"), "CNY", AmountMode.NET);

    assertEquals(new BigDecimal("100.00"), result.netAmount());
    assertEquals(new BigDecimal("13.00"), result.taxAmount());
    assertEquals(new BigDecimal("113.00"), result.grossAmount());
  }

  @Test
  void calculatesInclusiveTaxByPuttingRoundingResidueIntoTax() {
    TaxRule rule = TaxRule.draft(1L, 10L, "CN", "RENT", TaxMode.TAX_INCLUSIVE,
        new BigDecimal("0.033"), FROM, UNTIL, 1);

    var result = TaxCalculator.calculate(rule, new BigDecimal("100.00"), "CNY", AmountMode.GROSS);

    assertEquals(new BigDecimal("96.81"), result.netAmount());
    assertEquals(new BigDecimal("3.19"), result.taxAmount());
    assertEquals(new BigDecimal("100.00"), result.netAmount().add(result.taxAmount()));
  }

  @Test
  void nonTaxableRuleReturnsZeroTax() {
    TaxRule rule = TaxRule.draft(1L, 10L, "CN", "DEPOSIT", TaxMode.NON_TAXABLE,
        BigDecimal.ZERO, FROM, UNTIL, 1);

    var result = TaxCalculator.calculate(rule, new BigDecimal("100.00"), "CNY", AmountMode.NET);

    assertEquals(new BigDecimal("0.00"), result.taxAmount());
    assertEquals(new BigDecimal("100.00"), result.netAmount());
    assertEquals(new BigDecimal("100.00"), result.grossAmount());
  }

  @Test
  void effectiveIntervalIsHalfOpenAndPublishedRuleIsImmutable() {
    TaxRule rule = TaxRule.draft(1L, 10L, "CN", "RENT", TaxMode.TAX_EXCLUSIVE,
        new BigDecimal("0.13"), FROM, UNTIL, 1);
    TaxRule adjacent = TaxRule.draft(2L, 10L, "CN", "RENT", TaxMode.TAX_EXCLUSIVE,
        new BigDecimal("0.09"), UNTIL, null, 2);

    assertFalse(rule.overlaps(adjacent));
    assertEquals(TaxRuleStatus.DRAFT, rule.status());
    rule.publish(FROM.minusSeconds(1));
    assertEquals(TaxRuleStatus.ACTIVE, rule.status());
    assertThrows(BusinessException.class, () -> rule.changeRate(new BigDecimal("0.09")));
  }

  @Test
  void categoryCodeCannotChangeAndSnapshotKeepsThePublishedRuleVersion() {
    TaxCategory category = TaxCategory.active(1L, 10L, "RENT", "Rent");
    TaxRule rule = TaxRule.draft(1L, 10L, "CN", "RENT", TaxMode.TAX_EXCLUSIVE,
        new BigDecimal("0.13"), FROM, UNTIL, 7);
    rule.publish(FROM);
    var calculation = TaxCalculator.calculate(rule, new BigDecimal("100.00"), "CNY", AmountMode.NET);
    TaxSnapshot snapshot = TaxSnapshot.from(rule, calculation);

    assertEquals("RENT", category.categoryCode());
    assertEquals(7, snapshot.ruleVersionNo());
    assertEquals(new BigDecimal("0.13000000"), snapshot.taxRateSnapshot());
    assertThrows(UnsupportedOperationException.class, () -> category.rename("Utilities"));
  }
}
