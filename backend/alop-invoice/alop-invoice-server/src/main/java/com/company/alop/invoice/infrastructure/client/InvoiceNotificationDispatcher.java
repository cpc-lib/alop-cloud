package com.company.alop.invoice.infrastructure.client;

import com.company.alop.invoice.api.event.InvoiceDeliveryRequestedEvent;

/** Port for dispatching invoice email delivery requests to Notification Service via Outbox/MQ. */
public interface InvoiceNotificationDispatcher {
  boolean dispatch(InvoiceDeliveryRequestedEvent event);
}
