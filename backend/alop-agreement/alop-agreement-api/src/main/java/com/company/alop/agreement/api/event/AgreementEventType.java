package com.company.alop.agreement.api.event;

/** Registry-canonical agreement event types produced by alop-agreement. */
public enum AgreementEventType {
  AGREEMENT_SIGNED("agreement.agreement.signed.v1", "Agreement"),
  AGREEMENT_EFFECTIVE("agreement.agreement.effective.v1", "Agreement"),
  AGREEMENT_EXPIRING("agreement.agreement.expiring.v1", "Agreement"),
  AGREEMENT_CLOSED("agreement.agreement.closed.v1", "Agreement"),
  AGREEMENT_PARTY_CHANGED("agreement.agreement.party-changed.v1", "Agreement"),
  RENEWAL_PRIORITY_CREATED("agreement.renewal-priority.created.v1", "RenewalPriority"),
  RESOURCE_TRANSFER_REQUESTED("agreement.resource-transfer.requested.v1", "ResourceTransfer"),
  RESOURCE_TRANSFER_COMPLETED("agreement.resource-transfer.completed.v1", "ResourceTransfer"),
  RESOURCE_TRANSFER_FAILED("agreement.resource-transfer.failed.v1", "ResourceTransfer");

  private final String wireName;
  private final String aggregateType;

  AgreementEventType(String wireName, String aggregateType) {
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
