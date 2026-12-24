package com.company.alop.integration.infrastructure.mq;

/** Port for publishing integration event envelopes via transactional Outbox or MQ. */
public interface IntegrationEventPublisher {

    void publish(IntegrationEventEnvelope envelope);
}
