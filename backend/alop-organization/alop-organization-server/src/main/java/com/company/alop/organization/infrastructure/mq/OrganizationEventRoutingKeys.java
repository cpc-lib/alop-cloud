package com.company.alop.organization.infrastructure.mq;

/**
 * RabbitMQ routing keys for {@code alop-organization} domain integration events.
 */
public final class OrganizationEventRoutingKeys {

  public static final String EXCHANGE = "alop.organization.events";
  public static final String CUSTOMER_OWNER_CHANGED = "organization.customer.owner.changed";
  public static final String RESOURCE_OWNER_CHANGED = "organization.resource.owner.changed";
  public static final String STRUCTURE_CHANGED = "organization.structure.changed";

  private OrganizationEventRoutingKeys() {
  }
}
