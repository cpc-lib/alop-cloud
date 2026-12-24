package com.company.alop.notification.domain.preference;

import com.company.alop.notification.api.enums.NotificationChannel;
import java.time.Instant;
import java.util.Objects;

/**
 * Suppression entry blocking deliveries to a bounced, complained, or unsubscribed address hash.
 */
public record RecipientSuppression(
    long tenantId,
    NotificationChannel channel,
    String addressHash,
    String reason,
    boolean active,
    Instant expiresAt) {

  public RecipientSuppression {
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    Objects.requireNonNull(channel, "channel must not be null");
    if (addressHash == null || addressHash.isBlank()) {
      throw new IllegalArgumentException("addressHash must not be blank");
    }
  }

  public boolean isEffectiveAt(Instant now) {
    if (!active) {
      return false;
    }
    return expiresAt == null || now.isBefore(expiresAt);
  }
}
