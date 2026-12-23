package com.company.alop.operations.infrastructure.mq;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** Routes inbound operations integration events by canonical eventType. */
public class OperationsEventRouter {

  private final Map<String, Consumer<String>> handlers = new ConcurrentHashMap<>();

  public OperationsEventRouter register(String eventType, Consumer<String> handler) {
    if (eventType == null || eventType.isBlank() || handler == null) {
      throw new IllegalArgumentException("eventType and handler are required");
    }
    handlers.put(eventType.trim(), handler);
    return this;
  }

  public boolean route(String eventType, String payload) {
    Objects.requireNonNull(payload, "payload must not be null");
    if (eventType == null || eventType.isBlank()) {
      throw new IllegalArgumentException("eventType is required");
    }
    Consumer<String> handler = handlers.get(eventType.trim());
    if (handler == null) {
      return false;
    }
    handler.accept(payload);
    return true;
  }
}
