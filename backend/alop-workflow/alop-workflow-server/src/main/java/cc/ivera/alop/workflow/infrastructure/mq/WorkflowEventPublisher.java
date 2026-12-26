package cc.ivera.alop.workflow.infrastructure.mq;

import cc.ivera.alop.workflow.domain.event.WorkflowDomainEvent;

/** Port for publishing workflow domain events to the messaging/outbox layer. */
public interface WorkflowEventPublisher {

    void publish(WorkflowDomainEvent event);
}
