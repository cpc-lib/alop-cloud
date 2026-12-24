package com.company.alop.tax.api.event;

/**
 * Published integration event types emitted by alop-tax.
 */
public enum TaxEventType {
  TAX_RULE_PUBLISHED("tax.rule.published.v1"),
  TAX_RULE_SUPERSEDED("tax.rule.superseded.v1"),
  TAX_RULE_EXPIRED("tax.rule.expired.v1"),
  TAX_RULE_CANCELLED("tax.rule.cancelled.v1"),
  TAX_CATEGORY_CREATED("tax.category.created.v1"),
  TAX_CATEGORY_DEACTIVATED("tax.category.deactivated.v1");

  private final String routingKey;

  TaxEventType(String routingKey) {
    this.routingKey = routingKey;
  }

  public String routingKey() {
    return routingKey;
  }
}
