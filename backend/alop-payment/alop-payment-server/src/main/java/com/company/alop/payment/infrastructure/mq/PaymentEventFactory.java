package com.company.alop.payment.infrastructure.mq;

import com.company.alop.payment.api.event.PaymentClosedEvent;
import com.company.alop.payment.api.event.PaymentEventEnvelope;
import com.company.alop.payment.api.event.PaymentEventType;
import com.company.alop.payment.api.event.PaymentSucceededEvent;
import com.company.alop.payment.api.event.PaymentUnknownEvent;
import com.company.alop.payment.api.event.RefundFailedEvent;
import com.company.alop.payment.api.event.RefundSucceededEvent;
import java.time.Instant;
import java.util.UUID;

/**
 * Constructs canonical {@link PaymentEventEnvelope} payloads for all published payment events.
 */
public final class PaymentEventFactory {

  public static final String EVENT_VERSION = "v1";

  public PaymentEventEnvelope<PaymentSucceededEvent> paymentSucceeded(
      long tenantId, String paymentNo, long aggregateVersion, String traceId, Instant occurredAt,
      PaymentSucceededEvent data) {
    return envelope(PaymentEventType.PAYMENT_SUCCEEDED, "PaymentOrder", paymentNo, aggregateVersion,
        tenantId, traceId, occurredAt, data);
  }

  public PaymentEventEnvelope<PaymentUnknownEvent> paymentUnknown(
      long tenantId, String paymentNo, long aggregateVersion, String traceId, Instant occurredAt,
      PaymentUnknownEvent data) {
    return envelope(PaymentEventType.PAYMENT_UNKNOWN, "PaymentOrder", paymentNo, aggregateVersion,
        tenantId, traceId, occurredAt, data);
  }

  public PaymentEventEnvelope<PaymentClosedEvent> paymentClosed(
      long tenantId, String paymentNo, long aggregateVersion, String traceId, Instant occurredAt,
      PaymentClosedEvent data) {
    return envelope(PaymentEventType.PAYMENT_CLOSED, "PaymentOrder", paymentNo, aggregateVersion,
        tenantId, traceId, occurredAt, data);
  }

  public PaymentEventEnvelope<RefundSucceededEvent> refundSucceeded(
      long tenantId, String refundNo, long aggregateVersion, String traceId, Instant occurredAt,
      RefundSucceededEvent data) {
    return envelope(PaymentEventType.REFUND_SUCCEEDED, "RefundOrder", refundNo, aggregateVersion,
        tenantId, traceId, occurredAt, data);
  }

  public PaymentEventEnvelope<RefundFailedEvent> refundFailed(
      long tenantId, String refundNo, long aggregateVersion, String traceId, Instant occurredAt,
      RefundFailedEvent data) {
    return envelope(PaymentEventType.REFUND_FAILED, "RefundOrder", refundNo, aggregateVersion,
        tenantId, traceId, occurredAt, data);
  }

  private <T> PaymentEventEnvelope<T> envelope(
      PaymentEventType type, String aggregateType, String aggregateId, long aggregateVersion,
      long tenantId, String traceId, Instant occurredAt, T data) {
    String eventId = UUID.randomUUID().toString();
    return new PaymentEventEnvelope<>(
        eventId,
        type.value(),
        EVENT_VERSION,
        aggregateType,
        aggregateId,
        aggregateVersion,
        tenantId,
        traceId == null ? eventId : traceId,
        eventId,
        occurredAt == null ? Instant.now() : occurredAt,
        data);
  }
}
