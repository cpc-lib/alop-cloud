package com.company.alop.notification.domain.receipt;

import com.company.alop.notification.api.enums.NotificationChannel;
import java.time.Instant;
import java.util.Objects;

/**
 * Normalized provider receipt command derived after webhook HMAC verification.
 */
public record ProviderReceiptCommand(
    NotificationChannel channel,
    String providerCode,
    String providerMessageId,
    String eventStatus,
    String reasonCode,
    Instant receivedAt) {

  public ProviderReceiptCommand {
    Objects.requireNonNull(channel, "channel must not be null");
    if (providerCode == null || providerCode.isBlank()) {
      throw new IllegalArgumentException("providerCode must not be blank");
    }
    Objects.requireNonNull(receivedAt, "receivedAt must not be null");
  }
}
