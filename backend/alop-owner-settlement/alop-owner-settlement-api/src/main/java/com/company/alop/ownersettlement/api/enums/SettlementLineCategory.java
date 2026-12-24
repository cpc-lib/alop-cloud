package com.company.alop.ownersettlement.api.enums;

/** Calculation priority ordering categories (INV-OS-5). */
public enum SettlementLineCategory {
  REVENUE(1),
  COMMISSION(2),
  PROPERTY_MANAGEMENT(3),
  MAINTENANCE(4),
  APPROVED_DEDUCTION(5),
  TAX_ADJUSTMENT(6);

  private final int priority;

  SettlementLineCategory(int priority) {
    this.priority = priority;
  }

  public int priority() {
    return priority;
  }

  public boolean isDeduction() {
    return this != REVENUE;
  }
}
