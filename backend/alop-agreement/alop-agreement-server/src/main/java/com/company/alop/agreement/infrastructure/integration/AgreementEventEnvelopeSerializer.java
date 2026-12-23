package com.company.alop.agreement.infrastructure.integration;

import com.company.alop.agreement.api.event.AgreementEventType;
import com.company.alop.agreement.domain.event.DomainEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Serializes domain events into frozen registry envelopes (event schema compliant). */
public final class AgreementEventEnvelopeSerializer {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private AgreementEventEnvelopeSerializer() {}

  public static String serialize(DomainEvent event, String eventId) {
    Objects.requireNonNull(event, "event must not be null");
    if (eventId == null || eventId.isBlank()) {
      throw new IllegalArgumentException("eventId must not be blank");
    }
    Map<String, Object> envelope = new LinkedHashMap<>();
    envelope.put("eventId", eventId);
    envelope.put("eventType", event.eventType());
    envelope.put("eventVersion", "1.0");
    envelope.put("aggregateType", event.aggregateType());
    envelope.put("aggregateId", event.aggregateId());
    envelope.put("aggregateVersion", event.aggregateVersion());
    envelope.put("tenantId", tenantIdValue(event));
    envelope.put("traceId", eventId);
    envelope.put("occurredAt", event.occurredAt().toString());
    envelope.put("data", event.data());
    try {
      return MAPPER.writeValueAsString(envelope);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize agreement event " + event.eventType(), ex);
    }
  }

  /**
   * Most agreement schemas declare tenantId as string, while party-changed and transfer-completed
   * declare it as integer. Keep the wire type aligned with each schema.
   */
  private static Object tenantIdValue(DomainEvent event) {
    if (AgreementEventType.AGREEMENT_PARTY_CHANGED.wireName().equals(event.eventType())
        || AgreementEventType.RESOURCE_TRANSFER_COMPLETED.wireName().equals(event.eventType())) {
      return event.tenantId();
    }
    return Long.toString(event.tenantId());
  }
}
