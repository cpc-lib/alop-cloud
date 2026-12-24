package com.company.alop.infra.infrastructure.mq;

import com.company.alop.infra.domain.event.InfraDomainEvent;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/** Thread-safe in-memory {@link InfraEventPublisher} recording emitted domain events. */
public class RecordingInfraEventPublisher implements InfraEventPublisher {

    private final CopyOnWriteArrayList<InfraDomainEvent> events = new CopyOnWriteArrayList<>();

    @Override
    public void publish(InfraDomainEvent event) {
        events.add(Objects.requireNonNull(event, "event must not be null"));
    }

    public List<InfraDomainEvent> publishedEvents() {
        return List.copyOf(events);
    }

    public void clear() {
        events.clear();
    }
}
