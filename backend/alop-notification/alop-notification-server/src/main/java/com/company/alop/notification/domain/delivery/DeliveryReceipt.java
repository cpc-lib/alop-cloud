package com.company.alop.notification.domain.delivery;

import java.util.Objects;

public record DeliveryReceipt(Type type, String providerMessageId) {

  public enum Type {
    DELIVERED,
    FAILED,
    BOUNCED
  }

  public DeliveryReceipt {
    Objects.requireNonNull(type, "type must not be null");
  }

  public static DeliveryReceipt delivered(String providerMessageId) {
    return new DeliveryReceipt(Type.DELIVERED, providerMessageId);
  }

  public static DeliveryReceipt failed(String providerMessageId) {
    return new DeliveryReceipt(Type.FAILED, providerMessageId);
  }

  public static DeliveryReceipt bounced(String providerMessageId) {
    return new DeliveryReceipt(Type.BOUNCED, providerMessageId);
  }
}
