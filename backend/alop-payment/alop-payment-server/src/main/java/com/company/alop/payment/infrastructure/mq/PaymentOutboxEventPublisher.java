package com.company.alop.payment.infrastructure.mq;

import com.company.alop.payment.api.event.PaymentEventEnvelope;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Publishes payment domain events via an outbox sink so business state and events commit atomically.
 */
public final class PaymentOutboxEventPublisher {

  private final Consumer<PaymentEventEnvelope<?>> outboxSink;

  public PaymentOutboxEventPublisher(Consumer<PaymentEventEnvelope<?>> outboxSink) {
    this.outboxSink = Objects.requireNonNull(outboxSink, "outboxSink must not be null");
  }

  public void publish(PaymentEventEnvelope<?> envelope) {
    Objects.requireNonNull(envelope, "envelope must not be null");
    outboxSink.accept(envelope);
  }
}
