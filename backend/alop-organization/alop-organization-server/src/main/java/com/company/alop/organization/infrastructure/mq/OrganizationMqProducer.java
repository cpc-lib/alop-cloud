package com.company.alop.organization.infrastructure.mq;

import com.company.alop.organization.api.event.CustomerOwnerChangedEvent;
import com.company.alop.organization.api.event.OrganizationEvent;
import com.company.alop.organization.api.event.OrganizationStructureChangedEvent;
import com.company.alop.organization.api.event.ResourceOwnerChangedEvent;
import com.company.alop.organization.infrastructure.integration.OrganizationEventPublisher;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * MQ producer adapter converting {@link OrganizationEvent}s into routed {@link OrganizationEventMessage}s.
 */
public class OrganizationMqProducer implements OrganizationEventPublisher {

  private final Consumer<OrganizationEventMessage> brokerSink;

  public OrganizationMqProducer(Consumer<OrganizationEventMessage> brokerSink) {
    this.brokerSink = Objects.requireNonNull(brokerSink, "brokerSink must not be null");
  }

  @Override
  public void publish(OrganizationEvent event) {
    Objects.requireNonNull(event, "event must not be null");
    String routingKey = switch (event) {
      case CustomerOwnerChangedEvent ignored -> OrganizationEventRoutingKeys.CUSTOMER_OWNER_CHANGED;
      case ResourceOwnerChangedEvent ignored -> OrganizationEventRoutingKeys.RESOURCE_OWNER_CHANGED;
      case OrganizationStructureChangedEvent ignored -> OrganizationEventRoutingKeys.STRUCTURE_CHANGED;
    };
    brokerSink.accept(new OrganizationEventMessage(
        event.eventId(), routingKey, event.tenantId(), event.occurredAt(), event));
  }
}
