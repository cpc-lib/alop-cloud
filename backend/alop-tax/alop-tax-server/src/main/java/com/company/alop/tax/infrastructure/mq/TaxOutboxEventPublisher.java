package com.company.alop.tax.infrastructure.mq;

import com.company.alop.tax.application.command.TaxEventPublisherPort;
import com.company.alop.tax.domain.event.TaxCategoryChangedDomainEvent;
import com.company.alop.tax.domain.event.TaxDomainEvent;
import com.company.alop.tax.domain.event.TaxRulePublishedDomainEvent;
import com.company.alop.tax.domain.event.TaxRuleStatusChangedDomainEvent;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Serializes {@link TaxDomainEvent} instances into {@link TaxEventEnvelope} payloads
 * and dispatches them to the configured outbox/broker sink.
 */
public class TaxOutboxEventPublisher implements TaxEventPublisherPort {

  private final Consumer<TaxEventEnvelope> sink;

  public TaxOutboxEventPublisher(Consumer<TaxEventEnvelope> sink) {
    this.sink = Objects.requireNonNull(sink, "sink must not be null");
  }

  @Override
  public void publish(TaxDomainEvent event) {
    Objects.requireNonNull(event, "event must not be null");
    String payloadJson = serialize(event);
    TaxEventEnvelope envelope = new TaxEventEnvelope(
        event.eventId(),
        event.eventType(),
        event.eventType(),
        event.tenantId(),
        event.aggregateId(),
        event.occurredAt(),
        payloadJson);
    sink.accept(envelope);
  }

  private static String serialize(TaxDomainEvent event) {
    if (event instanceof TaxRulePublishedDomainEvent e) {
      return "{\"eventId\":\"" + esc(e.eventId())
          + "\",\"eventType\":\"" + esc(e.eventType())
          + "\",\"ruleId\":" + e.aggregateId()
          + ",\"versionNo\":" + e.versionNo()
          + ",\"scope\":\"" + esc(e.scope())
          + "\",\"tenantId\":" + e.tenantId()
          + ",\"jurisdictionCode\":\"" + esc(e.jurisdictionCode())
          + "\",\"taxCategoryCode\":\"" + esc(e.taxCategoryCode())
          + "\",\"taxMode\":\"" + esc(e.taxMode().name())
          + "\",\"taxRate\":\"" + e.taxRate().toPlainString()
          + "\",\"effectiveFrom\":\"" + e.effectiveFrom()
          + "\",\"effectiveUntil\":" + (e.effectiveUntil() == null ? "null" : "\"" + e.effectiveUntil() + "\"")
          + ",\"occurredAt\":\"" + e.occurredAt() + "\"}";
    }
    if (event instanceof TaxRuleStatusChangedDomainEvent e) {
      return "{\"eventId\":\"" + esc(e.eventId())
          + "\",\"eventType\":\"" + esc(e.eventType())
          + "\",\"ruleId\":" + e.aggregateId()
          + ",\"versionNo\":" + e.versionNo()
          + ",\"tenantId\":" + e.tenantId()
          + ",\"fromStatus\":\"" + esc(e.fromStatus().name())
          + "\",\"toStatus\":\"" + esc(e.toStatus().name())
          + "\",\"reason\":" + (e.reason() == null ? "null" : "\"" + esc(e.reason()) + "\"")
          + ",\"occurredAt\":\"" + e.occurredAt() + "\"}";
    }
    TaxCategoryChangedDomainEvent e = (TaxCategoryChangedDomainEvent) event;
    return "{\"eventId\":\"" + esc(e.eventId())
        + "\",\"eventType\":\"" + esc(e.eventType())
        + "\",\"categoryId\":" + e.aggregateId()
        + ",\"tenantId\":" + e.tenantId()
        + ",\"categoryCode\":\"" + esc(e.categoryCode())
        + "\",\"categoryName\":\"" + esc(e.categoryName())
        + "\",\"active\":" + e.active()
        + ",\"occurredAt\":\"" + e.occurredAt() + "\"}";
  }

  private static String esc(String raw) {
    return raw == null ? "" : raw.replace("\\", "\\\\").replace("\"", "\\\"");
  }
}
