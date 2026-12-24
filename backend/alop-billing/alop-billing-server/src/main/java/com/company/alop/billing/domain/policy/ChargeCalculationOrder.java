package com.company.alop.billing.domain.policy;

/**
 * Frozen calculation order mandated by Billing V7.0 SPEC:
 * Base -> Proration -> Escalation -> Discount -> Waiver -> Tax -> Rounding.
 */
public enum ChargeCalculationOrder {
  BASE(1),
  PRORATION(2),
  ESCALATION(3),
  DISCOUNT(4),
  WAIVER(5),
  TAX(6),
  ROUNDING(7);

  private final int sequence;

  ChargeCalculationOrder(int sequence) {
    this.sequence = sequence;
  }

  public int sequence() {
    return sequence;
  }
}
