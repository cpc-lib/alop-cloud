package cc.ivera.alop.invoice.infrastructure.client;

import cc.ivera.alop.invoice.api.event.InvoiceDeliveryRequestedEvent;

/** Port for dispatching invoice email delivery requests to Notification Service via Outbox/MQ. */
public interface InvoiceNotificationDispatcher {
  boolean dispatch(InvoiceDeliveryRequestedEvent event);
}
