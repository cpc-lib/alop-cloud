package com.company.alop.notification.application.service;

import java.util.Map;

/**
 * Anticorruption port for external SMS delivery providers.
 * Unconfigured adapters must return {@code UNCONFIGURED} rather than fabricating {@code SENT}.
 */
@FunctionalInterface
public interface SmsDeliveryPort {

  record SmsSendRequest(String messageNo, String phone, String templateCode, Map<String, String> params) {
  }

  record DeliveryOutcome(String status, String providerMessageId, String detail) {
    public static DeliveryOutcome unconfigured() {
      return new DeliveryOutcome("UNCONFIGURED", null, "SMS provider credentials not configured");
    }
  }

  DeliveryOutcome send(SmsSendRequest request);

  static SmsDeliveryPort unconfigured() {
    return req -> DeliveryOutcome.unconfigured();
  }
}
