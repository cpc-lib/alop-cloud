package com.company.alop.invoice.infrastructure.client;

import com.company.alop.invoice.api.event.InvoiceDeliveryRequestedEvent;

/**
 * Fail-closed default dispatcher used when RabbitMQ/Notification transport is not configured.
 * Never fabricates successful email delivery.
 */
public final class UnconfiguredInvoiceNotificationDispatcher implements InvoiceNotificationDispatcher {

  @Override
  public boolean dispatch(InvoiceDeliveryRequestedEvent event) {
    return false;
  }
}
