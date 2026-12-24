package com.company.alop.organization.infrastructure.integration;

import com.company.alop.organization.api.event.OrganizationEvent;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Thread-safe in-memory {@link OrganizationEventPublisher} for local execution and deterministic testing.
 */
public class InMemoryOrganizationEventPublisher implements OrganizationEventPublisher {

  private final List<OrganizationEvent> events = new CopyOnWriteArrayList<>();

  @Override
  public void publish(OrganizationEvent event) {
    events.add(Objects.requireNonNull(event, "event must not be null"));
  }

  public List<OrganizationEvent> publishedEvents() {
    return List.copyOf(events);
  }

  public void clear() {
    events.clear();
  }
}
