package com.company.alop.organization.infrastructure.integration;

import com.company.alop.organization.api.event.CustomerOwnerChangedEvent;
import com.company.alop.organization.api.event.OrganizationEvent;
import com.company.alop.organization.api.event.OrganizationStructureChangedEvent;
import com.company.alop.organization.api.event.ResourceOwnerChangedEvent;
import com.company.alop.organization.domain.event.CustomerOwnerChangedDomainEvent;
import com.company.alop.organization.domain.event.DomainEvent;
import com.company.alop.organization.domain.event.OrganizationUnitMovedDomainEvent;
import com.company.alop.organization.domain.event.ResourceOwnerChangedDomainEvent;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Translates internal {@link DomainEvent}s into versioned API {@link OrganizationEvent} contracts
 * and dispatches them to an {@link OrganizationEventPublisher}.
 */
public class OrganizationOutboxAdapter {

  private final OrganizationEventPublisher publisher;
  private final Supplier<String> eventIdGenerator;

  public OrganizationOutboxAdapter(OrganizationEventPublisher publisher) {
    this(publisher, () -> UUID.randomUUID().toString());
  }

  public OrganizationOutboxAdapter(OrganizationEventPublisher publisher, Supplier<String> eventIdGenerator) {
    this.publisher = Objects.requireNonNull(publisher, "publisher must not be null");
    this.eventIdGenerator = Objects.requireNonNull(eventIdGenerator, "eventIdGenerator must not be null");
  }

  public void forward(DomainEvent domainEvent) {
    Objects.requireNonNull(domainEvent, "domainEvent must not be null");
    String eventId = eventIdGenerator.get();
    OrganizationEvent integrationEvent = switch (domainEvent) {
      case CustomerOwnerChangedDomainEvent e -> new CustomerOwnerChangedEvent(
          eventId, e.tenantId(), e.customerId(), e.oldOwnerId(), e.newOwnerId(),
          e.reason(), e.changedBy(), e.occurredAt());
      case ResourceOwnerChangedDomainEvent e -> new ResourceOwnerChangedEvent(
          eventId, e.tenantId(), e.resourceType(), e.resourceId(), e.oldOwnerId(), e.newOwnerId(),
          e.reason(), e.changedBy(), e.occurredAt());
      case OrganizationUnitMovedDomainEvent e -> new OrganizationStructureChangedEvent(
          eventId, e.tenantId(), e.orgUnitId(), e.previousParentId(), e.newParentId(),
          "MOVED", e.occurredAt());
      default -> throw new IllegalArgumentException(
          "Unsupported domain event type: " + domainEvent.getClass().getName());
    };
    publisher.publish(integrationEvent);
  }
}
