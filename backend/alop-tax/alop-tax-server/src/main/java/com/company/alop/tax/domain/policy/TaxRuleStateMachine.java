package com.company.alop.tax.domain.policy;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.tax.api.enums.TaxRuleStatus;
import com.company.alop.tax.domain.model.TaxErrors;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Enforces the Tax Rule lifecycle defined in {@code spec/alop-v7.0/02-domain/tax/STATE-MACHINE.md}:
 *
 * <pre>
 * DRAFT -&gt; PENDING_APPROVAL -&gt; ACTIVE -&gt; EXPIRED
 * PENDING_APPROVAL -&gt; DRAFT (on rejection)
 * ACTIVE -&gt; SUPERSEDED
 * DRAFT -&gt; CANCELLED
 * </pre>
 *
 * ACTIVE and SUPERSEDED rules are immutable.
 */
public final class TaxRuleStateMachine {

  private static final Map<TaxRuleStatus, Set<TaxRuleStatus>> ALLOWED_TRANSITIONS;

  static {
    EnumMap<TaxRuleStatus, Set<TaxRuleStatus>> map = new EnumMap<>(TaxRuleStatus.class);
    map.put(TaxRuleStatus.DRAFT, EnumSet.of(TaxRuleStatus.PENDING_APPROVAL, TaxRuleStatus.CANCELLED));
    map.put(TaxRuleStatus.PENDING_APPROVAL, EnumSet.of(TaxRuleStatus.ACTIVE, TaxRuleStatus.DRAFT));
    map.put(TaxRuleStatus.ACTIVE, EnumSet.of(TaxRuleStatus.EXPIRED, TaxRuleStatus.SUPERSEDED));
    map.put(TaxRuleStatus.EXPIRED, EnumSet.noneOf(TaxRuleStatus.class));
    map.put(TaxRuleStatus.SUPERSEDED, EnumSet.noneOf(TaxRuleStatus.class));
    map.put(TaxRuleStatus.CANCELLED, EnumSet.noneOf(TaxRuleStatus.class));
    ALLOWED_TRANSITIONS = Map.copyOf(map);
  }

  private TaxRuleStateMachine() {
  }

  public static boolean canTransition(TaxRuleStatus from, TaxRuleStatus to) {
    Objects.requireNonNull(from, "from status must not be null");
    Objects.requireNonNull(to, "to status must not be null");
    return ALLOWED_TRANSITIONS.getOrDefault(from, Set.of()).contains(to);
  }

  public static void validateTransition(TaxRuleStatus from, TaxRuleStatus to) {
    if (!canTransition(from, to)) {
      if (isImmutable(from)) {
        throw new BusinessException(TaxErrors.IMMUTABLE_RULE);
      }
      throw new BusinessException(TaxErrors.INVALID_TRANSITION);
    }
  }

  public static boolean isImmutable(TaxRuleStatus status) {
    Objects.requireNonNull(status, "status must not be null");
    return status == TaxRuleStatus.ACTIVE
        || status == TaxRuleStatus.SUPERSEDED
        || status == TaxRuleStatus.EXPIRED
        || status == TaxRuleStatus.CANCELLED;
  }

  public static boolean isTerminal(TaxRuleStatus status) {
    Objects.requireNonNull(status, "status must not be null");
    return status == TaxRuleStatus.EXPIRED
        || status == TaxRuleStatus.SUPERSEDED
        || status == TaxRuleStatus.CANCELLED;
  }
}
