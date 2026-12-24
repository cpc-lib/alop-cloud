package com.company.alop.tax.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.tax.api.enums.TaxMode;
import com.company.alop.tax.api.enums.TaxRuleStatus;
import com.company.alop.tax.domain.model.TaxErrors;
import com.company.alop.tax.domain.policy.TaxRoundingPolicy;
import com.company.alop.tax.domain.policy.TaxRuleStateMachine;
import com.company.alop.tax.domain.policy.TaxScopePolicy;
import com.company.alop.tax.domain.specification.TaxRuleOverlapSpecification;
import com.company.alop.tax.domain.specification.TaxRuleParameterSpecification;
import com.company.alop.tax.domain.specification.TaxRuleResolutionSpecification;
import com.company.alop.tax.domain.taxrule.TaxRule;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class TaxPolicyAndSpecificationTest {

  private static final Instant T1 = Instant.parse("2026-01-01T00:00:00Z");
  private static final Instant T2 = Instant.parse("2026-03-01T00:00:00Z");
  private static final Instant T3 = Instant.parse("2026-04-01T00:00:00Z");
  private static final Instant T4 = Instant.parse("2026-07-01T00:00:00Z");

  @Test
  void stateMachineEnforcesAllowedTransitionsAndImmutability() {
    assertTrue(TaxRuleStateMachine.canTransition(TaxRuleStatus.DRAFT, TaxRuleStatus.PENDING_APPROVAL));
    assertTrue(TaxRuleStateMachine.canTransition(TaxRuleStatus.PENDING_APPROVAL, TaxRuleStatus.ACTIVE));
    assertTrue(TaxRuleStateMachine.canTransition(TaxRuleStatus.PENDING_APPROVAL, TaxRuleStatus.DRAFT));
    assertTrue(TaxRuleStateMachine.canTransition(TaxRuleStatus.DRAFT, TaxRuleStatus.CANCELLED));
    assertTrue(TaxRuleStateMachine.canTransition(TaxRuleStatus.ACTIVE, TaxRuleStatus.EXPIRED));
    assertTrue(TaxRuleStateMachine.canTransition(TaxRuleStatus.ACTIVE, TaxRuleStatus.SUPERSEDED));

    assertFalse(TaxRuleStateMachine.canTransition(TaxRuleStatus.DRAFT, TaxRuleStatus.EXPIRED));
    assertFalse(TaxRuleStateMachine.canTransition(TaxRuleStatus.SUPERSEDED, TaxRuleStatus.ACTIVE));

    BusinessException immutable = assertThrows(BusinessException.class,
        () -> TaxRuleStateMachine.validateTransition(TaxRuleStatus.ACTIVE, TaxRuleStatus.DRAFT));
    assertEquals(TaxErrors.IMMUTABLE_RULE.code(), immutable.error().code());

    BusinessException invalid = assertThrows(BusinessException.class,
        () -> TaxRuleStateMachine.validateTransition(TaxRuleStatus.DRAFT, TaxRuleStatus.SUPERSEDED));
    assertEquals(TaxErrors.INVALID_TRANSITION.code(), invalid.error().code());

    assertTrue(TaxRuleStateMachine.isImmutable(TaxRuleStatus.ACTIVE));
    assertTrue(TaxRuleStateMachine.isImmutable(TaxRuleStatus.SUPERSEDED));
    assertTrue(TaxRuleStateMachine.isTerminal(TaxRuleStatus.CANCELLED));
    assertFalse(TaxRuleStateMachine.isImmutable(TaxRuleStatus.DRAFT));
  }

  @Test
  void roundingPolicyRoundsFinalAggregateOnlyAndValidatesCurrency() {
    // Each 0.334 would round to 0.33 individually (sum 0.99), but unrounded sum 1.002 rounds to 1.00
    BigDecimal aggregated = TaxRoundingPolicy.sumAndRoundOnce(List.of(
        new BigDecimal("0.334"), new BigDecimal("0.334"), new BigDecimal("0.334")));
    assertEquals(new BigDecimal("1.00"), aggregated);

    assertEquals(new BigDecimal("0.13000000"), TaxRoundingPolicy.normalizeRate(new BigDecimal("0.13")));
    assertThrows(IllegalArgumentException.class, () -> TaxRoundingPolicy.normalizeRate(new BigDecimal("-0.01")));
    assertEquals("CNY", TaxRoundingPolicy.normalizeCurrency(" cny "));
    assertThrows(IllegalArgumentException.class, () -> TaxRoundingPolicy.normalizeCurrency("CN1"));
    assertThrows(IllegalArgumentException.class, () -> TaxRoundingPolicy.normalizeCurrency("US"));
  }

  @Test
  void scopePolicyIsolatesTenantsAndProtectsPlatformRules() {
    assertTrue(TaxScopePolicy.canView(10L, false, 0L));
    assertTrue(TaxScopePolicy.canView(10L, false, 10L));
    assertFalse(TaxScopePolicy.canView(10L, false, 20L));
    assertTrue(TaxScopePolicy.canView(10L, true, 20L));

    assertFalse(TaxScopePolicy.canManage(10L, false, 0L));
    assertTrue(TaxScopePolicy.canManage(0L, true, 0L));
    assertTrue(TaxScopePolicy.canManage(10L, false, 10L));
    assertFalse(TaxScopePolicy.canManage(10L, false, 20L));

    BusinessException forbidden = assertThrows(BusinessException.class,
        () -> TaxScopePolicy.requireManageAccess(10L, false, 20L));
    assertEquals(TaxErrors.RULE_FORBIDDEN.code(), forbidden.error().code());
  }

  @Test
  void overlapSpecificationDetectsHalfOpenConflictsAndAllowsAdjacentAndCrossScope() {
    TaxRule existing = TaxRule.reconstitute(1L, 10L, "CN", "RENT", TaxMode.TAX_EXCLUSIVE,
        new BigDecimal("0.13"), T2, T4, 1, TaxRuleStatus.ACTIVE);
    TaxRule overlapping = TaxRule.draft(2L, 10L, "CN", "RENT", TaxMode.TAX_EXCLUSIVE,
        new BigDecimal("0.09"), T1, T3, 2);
    TaxRule adjacent = TaxRule.draft(3L, 10L, "CN", "RENT", TaxMode.TAX_EXCLUSIVE,
        new BigDecimal("0.09"), T1, T2, 3);
    TaxRule platformRule = TaxRule.draft(4L, 0L, "CN", "RENT", TaxMode.TAX_EXCLUSIVE,
        new BigDecimal("0.06"), T1, T4, 1);

    assertTrue(TaxRuleOverlapSpecification.overlapsActive(overlapping, List.of(existing)));
    BusinessException ex = assertThrows(BusinessException.class,
        () -> TaxRuleOverlapSpecification.requireNoActiveOverlap(overlapping, List.of(existing)));
    assertEquals(TaxErrors.INTERVAL_OVERLAP.code(), ex.error().code());

    assertFalse(TaxRuleOverlapSpecification.overlapsActive(adjacent, List.of(existing)));
    assertFalse(TaxRuleOverlapSpecification.overlapsActive(platformRule, List.of(existing)));
  }

  @Test
  void resolutionSpecificationPrefersTenantOverPlatformAndIsolatesJurisdictions() {
    TaxRule platformCn = TaxRule.reconstitute(1L, 0L, "CN", "RENT", TaxMode.TAX_EXCLUSIVE,
        new BigDecimal("0.09"), T1, null, 1, TaxRuleStatus.ACTIVE);
    TaxRule tenantCn = TaxRule.reconstitute(2L, 10L, "CN", "RENT", TaxMode.TAX_EXCLUSIVE,
        new BigDecimal("0.13"), T1, null, 1, TaxRuleStatus.ACTIVE);
    TaxRule platformUs = TaxRule.reconstitute(3L, 0L, "US", "RENT", TaxMode.TAX_EXCLUSIVE,
        new BigDecimal("0.05"), T1, null, 1, TaxRuleStatus.ACTIVE);

    var resolvedForTenant10 = TaxRuleResolutionSpecification.resolveEffective(
        List.of(platformCn, tenantCn, platformUs), 10L, "CN", "RENT", T2).orElseThrow();
    assertEquals(2L, resolvedForTenant10.id());

    var resolvedForTenant20 = TaxRuleResolutionSpecification.resolveEffective(
        List.of(platformCn, tenantCn, platformUs), 20L, "CN", "RENT", T2).orElseThrow();
    assertEquals(1L, resolvedForTenant20.id());

    var resolvedUs = TaxRuleResolutionSpecification.resolveEffective(
        List.of(platformCn, tenantCn, platformUs), 10L, "US", "RENT", T2).orElseThrow();
    assertEquals(3L, resolvedUs.id());

    assertTrue(TaxRuleResolutionSpecification.resolveEffective(
        List.of(platformCn), 10L, "JP", "RENT", T2).isEmpty());
  }

  @Test
  void parameterSpecificationRejectsInvalidRules() {
    assertThrows(BusinessException.class, () -> TaxRuleParameterSpecification.validate(
        10L, "CN", "RENT", TaxMode.NON_TAXABLE, new BigDecimal("0.05"), T1, T4));
    assertThrows(BusinessException.class, () -> TaxRuleParameterSpecification.validate(
        10L, "CN", "RENT", TaxMode.TAX_EXCLUSIVE, new BigDecimal("0.13"), T4, T1));
    assertThrows(BusinessException.class, () -> TaxRuleParameterSpecification.validate(
        10L, " ", "RENT", TaxMode.TAX_EXCLUSIVE, new BigDecimal("0.13"), T1, T4));
  }
}
