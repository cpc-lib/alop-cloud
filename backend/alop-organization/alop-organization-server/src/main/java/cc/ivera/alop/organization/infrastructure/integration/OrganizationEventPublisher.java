package cc.ivera.alop.organization.infrastructure.integration;

import cc.ivera.alop.organization.api.event.OrganizationEvent;

/**
 * Integration port for publishing {@link OrganizationEvent} contracts to downstream consumers.
 */
@FunctionalInterface
public interface OrganizationEventPublisher {

  void publish(OrganizationEvent event);
}
