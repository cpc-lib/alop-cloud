package com.company.alop.ownersettlement.infrastructure.mq;

import com.company.alop.ownersettlement.api.event.BatchCreatedStageEvent;
import com.company.alop.ownersettlement.api.event.StatementApprovedEvent;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Publishes Owner Settlement events via outbox pattern with deterministic routing keys. */
public final class OwnerSettlementEventPublisher {

  private final List<OwnerSettlementEventEnvelope> outbox = new CopyOnWriteArrayList<>();

  public void publishStatementApproved(StatementApprovedEvent event) {
    outbox.add(new OwnerSettlementEventEnvelope(
        event.eventId(),
        StatementApprovedEvent.EVENT_TYPE,
        "owner-settlement.statement.approved.v1",
        event.tenantId(),
        event.idempotencyKey(),
        event,
        event.occurredAt()));
  }

  public void publishBatchCreated(BatchCreatedStageEvent event) {
    outbox.add(new OwnerSettlementEventEnvelope(
        event.eventId(),
        BatchCreatedStageEvent.EVENT_TYPE,
        "owner-settlement.batch.created.v1",
        event.tenantId(),
        event.tenantId() + ":" + event.batchId(),
        event,
        event.occurredAt()));
  }

  public List<OwnerSettlementEventEnvelope> publishedEvents() {
    return List.copyOf(outbox);
  }
}
