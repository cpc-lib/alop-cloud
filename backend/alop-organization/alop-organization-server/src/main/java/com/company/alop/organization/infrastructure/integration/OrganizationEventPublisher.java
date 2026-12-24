package com.company.alop.organization.infrastructure.integration;

import com.company.alop.organization.api.event.OrganizationEvent;

/**
 * Integration port for publishing {@link OrganizationEvent} contracts to downstream consumers.
 */
@FunctionalInterface
public interface OrganizationEventPublisher {

  void publish(OrganizationEvent event);
}
