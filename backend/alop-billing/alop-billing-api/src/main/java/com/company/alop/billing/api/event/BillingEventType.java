package com.company.alop.billing.api.event;

public enum BillingEventType {
  BILL_ISSUED("billing.bill.issued.v1", "Bill"),
  BILL_CANCELLED("billing.bill.cancelled.v1", "Bill"),
  UTILITY_CHARGE_BILLED("billing.utility-charge.billed.v1", "Bill"),
  PROPERTY_FEE_BILLED("billing.property-fee.billed.v1", "Bill"),
  UTILITY_USAGE_CALCULATED("billing.utility-usage.calculated.v1", "UtilityUsagePeriod"),
  UTILITY_USAGE_CORRECTED("billing.utility-usage.corrected.v1", "Bill");

  private final String wireName;
  private final String aggregateType;

  BillingEventType(String wireName, String aggregateType) {
    this.wireName = wireName;
    this.aggregateType = aggregateType;
  }

  public String wireName() {
    return wireName;
  }

  public String aggregateType() {
    return aggregateType;
  }
}
