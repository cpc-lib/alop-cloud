package com.company.alop.invoice.api.event;

/** Canonical event type names for the Invoice bounded context (V7.0 / V6.4). */
public final class InvoiceEventTypes {
  public static final String INVOICE_ISSUED = "invoice.invoice.issued.v1";
  public static final String INVOICE_RED_FLUSHED = "invoice.invoice.red-flushed.v1";
  public static final String INVOICE_DELIVERY_REQUESTED = "invoice.invoice.delivery-requested.v1";

  public static final String NOTIFICATION_DELIVERY_SENT = "notification.delivery.sent.v1";
  public static final String NOTIFICATION_DELIVERY_FAILED = "notification.delivery.failed.v1";
  public static final String NOTIFICATION_DELIVERY_BOUNCED = "notification.delivery.bounced.v1";

  private InvoiceEventTypes() {}
}
