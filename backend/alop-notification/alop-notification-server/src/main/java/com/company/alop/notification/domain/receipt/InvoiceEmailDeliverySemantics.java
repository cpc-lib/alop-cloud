package com.company.alop.notification.domain.receipt;

import com.company.alop.notification.domain.delivery.NotificationDeliveryStatus;
import com.company.alop.notification.domain.model.ProviderCapability;
import java.util.Objects;

/**
 * Enforces SMTP/email honesty rule from DOMAIN-SPEC section 15:
 * accepting an email via SMTP moves delivery to {@code SENT}, never {@code DELIVERED}.
 * Only an explicit delivery receipt from a receipt-capable provider transitions {@code SENT -> DELIVERED}.
 */
public final class InvoiceEmailDeliverySemantics {

  private InvoiceEmailDeliverySemantics() {}

  public static NotificationDeliveryStatus statusAfterProviderAccepted(ProviderCapability capability) {
    Objects.requireNonNull(capability, "capability must not be null");
    // Even when a provider supports delivery receipts, acceptance itself is always SENT.
    return NotificationDeliveryStatus.SENT;
  }

  public static NotificationDeliveryStatus resolveReceiptStatus(
      NotificationDeliveryStatus currentStatus,
      ProviderCapability capability,
      String receiptEvent) {
    Objects.requireNonNull(currentStatus, "currentStatus must not be null");
    Objects.requireNonNull(capability, "capability must not be null");
    if (currentStatus != NotificationDeliveryStatus.SENT) {
      return currentStatus;
    }
    String norm = receiptEvent == null ? "" : receiptEvent.trim().toUpperCase();
    return switch (norm) {
      case "BOUNCE", "BOUNCED" -> NotificationDeliveryStatus.BOUNCED;
      case "FAILED", "FAIL" -> NotificationDeliveryStatus.FAILED;
      case "REJECTED", "REJECT" -> NotificationDeliveryStatus.REJECTED;
      case "DELIVERED" -> capability.deliveryReceipt()
          ? NotificationDeliveryStatus.DELIVERED
          : NotificationDeliveryStatus.SENT;
      default -> currentStatus;
    };
  }
}
