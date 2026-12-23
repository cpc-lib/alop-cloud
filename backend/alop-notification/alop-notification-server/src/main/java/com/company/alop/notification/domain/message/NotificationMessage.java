package com.company.alop.notification.domain.message;

import java.util.Map;

public final class NotificationMessage {

  private final long tenantId;
  private final String businessType;
  private final long businessId;
  private final String ruleCode;
  private final String dedupKey;
  private final Map<String, Long> deliveryIds;
  private NotificationMessageStatus status;

  private NotificationMessage(
      long tenantId, String businessType, long businessId, String ruleCode,
      String dedupKey, Map<String, Long> deliveryIds) {
    if (tenantId <= 0 || businessId <= 0) {
      throw new IllegalArgumentException("tenantId and businessId must be positive");
    }
    this.tenantId = tenantId;
    this.businessType = requireText(businessType, "businessType");
    this.businessId = businessId;
    this.ruleCode = requireText(ruleCode, "ruleCode");
    this.dedupKey = requireText(dedupKey, "dedupKey");
    this.deliveryIds = Map.copyOf(deliveryIds);
    this.status = NotificationMessageStatus.CREATED;
  }

  public static NotificationMessage created(
      long tenantId, String businessType, long businessId, String ruleCode,
      String dedupKey, Map<String, Long> deliveryIds) {
    if (deliveryIds == null || deliveryIds.isEmpty()) {
      throw new IllegalArgumentException("at least one delivery is required");
    }
    return new NotificationMessage(tenantId, businessType, businessId, ruleCode, dedupKey, deliveryIds);
  }

  public NotificationMessageStatus status() {
    return status;
  }

  public void queue() {
    requireState(NotificationMessageStatus.CREATED);
    status = NotificationMessageStatus.QUEUED;
  }

  public void start() {
    requireState(NotificationMessageStatus.QUEUED);
    status = NotificationMessageStatus.PROCESSING;
  }

  public void completeAll() {
    requireState(NotificationMessageStatus.PROCESSING);
    status = NotificationMessageStatus.COMPLETED;
  }

  public void completePartial() {
    requireState(NotificationMessageStatus.PROCESSING);
    status = NotificationMessageStatus.PARTIALLY_COMPLETED;
  }

  public void failFinal() {
    requireState(NotificationMessageStatus.PROCESSING);
    status = NotificationMessageStatus.FAILED;
  }

  public void cancel() {
    if (status != NotificationMessageStatus.CREATED && status != NotificationMessageStatus.QUEUED) {
      throw new IllegalStateException("Message cannot be cancelled from " + status);
    }
    status = NotificationMessageStatus.CANCELLED;
  }

  private void requireState(NotificationMessageStatus expected) {
    if (status != expected) {
      throw new IllegalStateException("Message must be " + expected + " but was " + status);
    }
  }

  private static String requireText(String value, String field) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException(field + " must not be blank");
    }
    return value.trim();
  }
}
