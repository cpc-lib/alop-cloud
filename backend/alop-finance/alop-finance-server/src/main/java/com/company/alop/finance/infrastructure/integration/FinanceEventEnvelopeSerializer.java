package com.company.alop.finance.infrastructure.integration;

import com.company.alop.finance.domain.event.DomainEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.lang.reflect.RecordComponent;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/** Serializes finance domain events into the frozen envelope contract. */
public final class FinanceEventEnvelopeSerializer {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private FinanceEventEnvelopeSerializer() {}

  public static String serialize(String eventId, String traceId, DomainEvent event) {
    Map<String, Object> envelope = new LinkedHashMap<>();
    envelope.put("eventId", eventId);
    envelope.put("eventType", event.eventType());
    envelope.put("eventVersion", "1.0");
    envelope.put("aggregateType", event.aggregateType());
    envelope.put("aggregateId", event.aggregateId());
    envelope.put("aggregateVersion", 0);
    envelope.put("tenantId", Long.toString(event.tenantId()));
    envelope.put("traceId", traceId == null ? eventId : traceId);
    envelope.put("occurredAt", event.occurredAt() == null ? Instant.now().toString() : event.occurredAt().toString());
    envelope.put("data", dataOf(event));
    try {
      return MAPPER.writeValueAsString(envelope);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize finance event envelope", ex);
    }
  }

  private static Map<String, Object> dataOf(DomainEvent event) {
    Map<String, Object> data = new LinkedHashMap<>();
    if (!event.getClass().isRecord()) {
      return data;
    }
    for (RecordComponent component : event.getClass().getRecordComponents()) {
      String name = component.getName();
      if ("occurredAt".equals(name)) {
        continue;
      }
      try {
        Object value = component.getAccessor().invoke(event);
        if (value instanceof Instant i) value = i.toString();
        else if (value instanceof LocalDate d) value = d.toString();
        data.put(name, value);
      } catch (ReflectiveOperationException ex) {
        throw new IllegalStateException("Failed to read event field " + name, ex);
      }
    }
    return data;
  }
}
