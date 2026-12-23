package com.company.alop.crm.api.event;

/** Canonical CRM integration event types. */
public enum CrmEventType {
  LEAD_CREATED("crm.lead.created.v1", "Lead"),
  CUSTOMER_CREATED("crm.customer.created.v1", "Customer"),
  OPPORTUNITY_STAGE_CHANGED("crm.opportunity.stage-changed.v1", "Opportunity"),
  VIEWING_COMPLETED("crm.viewing.completed.v1", "Viewing"),
  QUOTATION_SENT("crm.quotation.sent.v1", "Quotation"),
  QUOTATION_ACCEPTED("crm.quotation.accepted.v1", "Quotation"),
  QUOTATION_EXPIRED("crm.quotation.expired.v1", "Quotation");

  private final String wireName;
  private final String aggregateType;

  CrmEventType(String wireName, String aggregateType) {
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
