package com.company.alop.workflow.infrastructure.mq;

import com.company.alop.workflow.domain.event.WorkflowDomainEvent;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/** Thread-safe in-memory {@link WorkflowEventPublisher} for local runs and unit tests. */
public final class InMemoryWorkflowEventPublisher implements WorkflowEventPublisher {

    private final List<WorkflowDomainEvent> published = new CopyOnWriteArrayList<>();

    @Override
    public void publish(WorkflowDomainEvent event) {
        published.add(Objects.requireNonNull(event, "event must not be null"));
    }

    public List<WorkflowDomainEvent> eventsForTenant(long tenantId) {
        return published.stream()
                .filter(event -> event.tenantId() == tenantId)
                .toList();
    }

    public List<WorkflowDomainEvent> allEvents() {
        return List.copyOf(published);
    }

    public void clear() {
        published.clear();
    }
}
