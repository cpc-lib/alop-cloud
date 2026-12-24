package com.company.alop.ownersettlement.interfaces.mq;

import com.company.alop.ownersettlement.api.event.ApPayableConfirmedEvent;
import com.company.alop.ownersettlement.api.event.SourceFactRefreshEvent;
import com.company.alop.ownersettlement.application.command.ConfirmApPayableCommand;
import com.company.alop.ownersettlement.application.saga.StatementPayableSagaCoordinator;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Idempotent Inbox consumer for Owner Settlement inbound events.
 *
 * <p>Consumed upstream events ({@code finance.collection.created.v1}, {@code billing.bill.issued.v1},
 * {@code billing.property-fee.billed.v1}, {@code billing.utility-charge.billed.v1},
 * {@code invoice.invoice.issued.v1}, {@code invoice.invoice.red-flushed.v1}) only trigger
 * eligibility refresh — authoritative calculation inputs are always re-fetched from upstream APIs.
 */
public final class OwnerSettlementEventConsumer {

  public static final Set<String> SUPPORTED_REFRESH_EVENTS = Set.of(
      "finance.collection.created.v1",
      "billing.bill.issued.v1",
      "billing.property-fee.billed.v1",
      "billing.utility-charge.billed.v1",
      "invoice.invoice.issued.v1",
      "invoice.invoice.red-flushed.v1");

  private final Set<String> processedEventIds = ConcurrentHashMap.newKeySet();
  private final List<SourceFactRefreshEvent> refreshSignals = new CopyOnWriteArrayList<>();
  private final StatementPayableSagaCoordinator sagaCoordinator;

  public OwnerSettlementEventConsumer(StatementPayableSagaCoordinator sagaCoordinator) {
    this.sagaCoordinator = Objects.requireNonNull(sagaCoordinator, "sagaCoordinator must not be null");
  }

  /** Returns {@code true} if the event was newly recorded; {@code false} for Inbox duplicates. */
  public boolean onSourceFactEvent(SourceFactRefreshEvent event) {
    Objects.requireNonNull(event, "event must not be null");
    if (!SUPPORTED_REFRESH_EVENTS.contains(event.eventType())) {
      return false;
    }
    if (!processedEventIds.add(event.eventId())) {
      return false;
    }
    refreshSignals.add(event);
    return true;
  }

  /** Handles AP confirmation callback event with Inbox deduplication. */
  public boolean onApPayableConfirmed(ApPayableConfirmedEvent event) {
    Objects.requireNonNull(event, "event must not be null");
    if (!processedEventIds.add(event.eventId())) {
      return false;
    }
    sagaCoordinator.confirmPayable(new ConfirmApPayableCommand(
        event.tenantId(), event.statementId(), event.apPayableId(),
        event.payableStatus(), event.idempotencyKey()));
    return true;
  }

  public List<SourceFactRefreshEvent> recordedRefreshSignals() {
    return Collections.unmodifiableList(refreshSignals);
  }
}
