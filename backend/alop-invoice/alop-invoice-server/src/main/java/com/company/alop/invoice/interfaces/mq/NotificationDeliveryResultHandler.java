package com.company.alop.invoice.interfaces.mq;

import com.company.alop.invoice.application.command.ApplyNotificationDeliveryResultCommand;
import com.company.alop.invoice.application.saga.InvoiceEmailDeliverySaga;
import com.company.alop.invoice.domain.delivery.DeliveryInstructionStatus;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Inbound MQ event handler for {@code notification.delivery.sent.v1}, {@code failed.v1}, and {@code bounced.v1}.
 * Updates only the delivery instruction lifecycle and never touches {@code Invoice.status=ISSUED}.
 */
public final class NotificationDeliveryResultHandler {

  private final InvoiceEmailDeliverySaga saga;

  public NotificationDeliveryResultHandler(InvoiceEmailDeliverySaga saga) {
    this.saga = Objects.requireNonNull(saga, "saga");
  }

  public Optional<DeliveryInstructionStatus> handle(
      long tenantId, long instructionId, String eventType, String failureReason, Instant occurredAt) {
    if (tenantId <= 0 || instructionId <= 0) {
      throw new IllegalArgumentException("tenantId and instructionId must be positive");
    }
    if (eventType == null || eventType.isBlank()) {
      throw new IllegalArgumentException("eventType must not be blank");
    }
    return saga.applyNotificationResult(new ApplyNotificationDeliveryResultCommand(
        tenantId, instructionId, eventType.trim(), failureReason, occurredAt));
  }
}
