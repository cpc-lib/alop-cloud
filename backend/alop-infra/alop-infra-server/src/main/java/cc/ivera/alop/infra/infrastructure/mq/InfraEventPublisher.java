package cc.ivera.alop.infra.infrastructure.mq;

import cc.ivera.alop.infra.domain.event.InfraDomainEvent;

/** Port for publishing {@code alop-infra} domain events to an outbox or message broker. */
public interface InfraEventPublisher {

    void publish(InfraDomainEvent event);
}
