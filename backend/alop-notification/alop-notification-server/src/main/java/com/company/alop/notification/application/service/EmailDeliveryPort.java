package com.company.alop.notification.application.service;

/**
 * Anticorruption port for external SMTP/email gateway providers.
 * Unconfigured adapters must return {@code UNCONFIGURED} rather than fabricating {@code SENT}.
 */
@FunctionalInterface
public interface EmailDeliveryPort {

  record EmailSendRequest(String messageNo, String toEmail, String subject, String htmlBody) {
  }

  SmsDeliveryPort.DeliveryOutcome send(EmailSendRequest request);

  static EmailDeliveryPort unconfigured() {
    return req -> SmsDeliveryPort.DeliveryOutcome.unconfigured();
  }
}
