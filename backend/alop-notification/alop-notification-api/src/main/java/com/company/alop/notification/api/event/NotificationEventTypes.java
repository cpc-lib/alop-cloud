package com.company.alop.notification.api.event;

/**
 * Canonical produced and consumed event names for alop-notification (DOMAIN-SPEC sections 7-8).
 */
public final class NotificationEventTypes {

  private NotificationEventTypes() {}

  // Produced events
  public static final String NOTIFICATION_QUEUED = "notification.notification.queued.v1";
  public static final String NOTIFICATION_SENT = "notification.notification.sent.v1";
  public static final String NOTIFICATION_DELIVERED = "notification.notification.delivered.v1";
  public static final String NOTIFICATION_FAILED = "notification.notification.failed.v1";
  public static final String NOTIFICATION_BOUNCED = "notification.notification.bounced.v1";
  public static final String NOTIFICATION_SUPPRESSED = "notification.notification.suppressed.v1";

  // Consumed business events
  public static final String AGREEMENT_EXPIRING = "agreement.agreement.expiring.v1";
  public static final String AGREEMENT_RENEWAL_PRIORITY_CREATED = "agreement.renewal-priority.created.v1";
  public static final String BILL_ISSUED = "billing.bill.issued.v1";
  public static final String RECEIVABLE_OVERDUE = "finance.receivable.overdue.v1";
  public static final String PAYMENT_SUCCEEDED = "payment.payment.succeeded.v1";
  public static final String REFUND_SUCCEEDED = "payment.refund.succeeded.v1";
  public static final String INVOICE_DELIVERY_REQUESTED = "invoice.invoice.delivery-requested.v1";
  public static final String RESERVATION_EXPIRING = "asset.reservation.expiring.v1";
  public static final String WORK_ORDER_SLA_VIOLATED = "operations.work-order.sla-violated.v1";
}
