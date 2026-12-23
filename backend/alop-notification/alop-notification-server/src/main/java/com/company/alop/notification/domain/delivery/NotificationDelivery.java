package com.company.alop.notification.domain.delivery;

import java.util.Objects;

public final class NotificationDelivery {

  private final long tenantId;
  private final long id;
  private final String channel;
  private NotificationDeliveryStatus status;
  private boolean resultUncertain;
  private String providerMessageId;

  private NotificationDelivery(long tenantId, long id, String channel) {
    if (tenantId <= 0 || id <= 0) {
      throw new IllegalArgumentException("tenantId and id must be positive");
    }
    this.tenantId = tenantId;
    this.id = id;
    this.channel = Objects.requireNonNull(channel, "channel must not be null").trim().toUpperCase();
    if (this.channel.isEmpty()) {
      throw new IllegalArgumentException("channel must not be blank");
    }
    this.status = NotificationDeliveryStatus.PENDING;
  }

  public static NotificationDelivery pending(long tenantId, long id, String channel) {
    return new NotificationDelivery(tenantId, id, channel);
  }

  public long tenantId() {
    return tenantId;
  }

  public long id() {
    return id;
  }

  public String channel() {
    return channel;
  }

  public NotificationDeliveryStatus status() {
    return status;
  }

  public boolean resultUncertain() {
    return resultUncertain;
  }

  public String providerMessageId() {
    return providerMessageId;
  }

  public void send() {
    if (status == NotificationDeliveryStatus.SENDING && resultUncertain) {
      throw new IllegalStateException("UNKNOWN provider result must be resolved before retry");
    }
    if (status != NotificationDeliveryStatus.PENDING && status != NotificationDeliveryStatus.RETRY_WAIT) {
      throw new IllegalStateException("Delivery cannot be sent from " + status);
    }
    status = NotificationDeliveryStatus.SENDING;
  }

  public void applyProviderResult(ProviderResult result) {
    Objects.requireNonNull(result, "result must not be null");
    if (status != NotificationDeliveryStatus.SENDING) {
      return;
    }
    switch (result.type()) {
      case ACCEPTED -> {
        status = NotificationDeliveryStatus.SENT;
        providerMessageId = result.providerMessageId();
        resultUncertain = false;
      }
      case UNKNOWN -> resultUncertain = true;
      case REJECTED -> status = NotificationDeliveryStatus.REJECTED;
      case TEMPORARY_FAILURE -> status = NotificationDeliveryStatus.RETRY_WAIT;
      case FINAL_FAILURE -> status = NotificationDeliveryStatus.FAILED;
    }
  }

  public void applyReceipt(DeliveryReceipt receipt) {
    Objects.requireNonNull(receipt, "receipt must not be null");
    if (status == NotificationDeliveryStatus.DELIVERED
        || status == NotificationDeliveryStatus.BOUNCED
        || status == NotificationDeliveryStatus.REJECTED
        || status == NotificationDeliveryStatus.FAILED) {
      return;
    }
    if (status != NotificationDeliveryStatus.SENT) {
      throw new IllegalStateException("Receipt cannot be applied from " + status);
    }
    if (providerMessageId != null && receipt.providerMessageId() != null
        && !providerMessageId.equals(receipt.providerMessageId())) {
      return;
    }
    switch (receipt.type()) {
      case DELIVERED -> status = NotificationDeliveryStatus.DELIVERED;
      case BOUNCED -> status = NotificationDeliveryStatus.BOUNCED;
      case FAILED -> status = NotificationDeliveryStatus.FAILED;
    }
  }
}
